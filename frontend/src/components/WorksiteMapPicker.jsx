import React, { useEffect, useRef, useState } from 'react';

const LEAFLET_CSS = 'https://unpkg.com/leaflet@1.9.4/dist/leaflet.css';
const LEAFLET_JS = 'https://unpkg.com/leaflet@1.9.4/dist/leaflet.js';
const DEFAULT_CENTER = [11.5564, 104.9282]; // Phnom Penh default center

let leafletPromise;
function loadLeaflet() {
  if (typeof window !== 'undefined' && window.L) {
    return Promise.resolve(window.L);
  }
  if (!leafletPromise) {
    leafletPromise = new Promise((resolve, reject) => {
      if (!document.querySelector(`link[href="${LEAFLET_CSS}"]`)) {
        const link = document.createElement('link');
        link.rel = 'stylesheet';
        link.href = LEAFLET_CSS;
        link.crossOrigin = '';
        document.head.appendChild(link);
      }
      const script = document.createElement('script');
      script.src = LEAFLET_JS;
      script.crossOrigin = '';
      script.onload = () => resolve(window.L);
      script.onerror = () => {
        leafletPromise = null;
        reject(new Error('Failed to load interactive map'));
      };
      document.head.appendChild(script);
    });
  }
  return leafletPromise;
}

/**
 * Interactive OpenStreetMap / Leaflet pin picker with a 100m geofence circle preview.
 * Lets Super Admin click anywhere on the map or use current GPS location to pin a worksite.
 */
export default function WorksiteMapPicker({ latitude, longitude, onSelect, readOnly = false }) {
  const containerRef = useRef(null);
  const mapRef = useRef(null);
  const markerRef = useRef(null);
  const circleRef = useRef(null);
  const onSelectRef = useRef(onSelect);
  const [mapError, setMapError] = useState('');
  const [locating, setLocating] = useState(false);
  const [searchQuery, setSearchQuery] = useState('');
  const [searching, setSearching] = useState(false);

  onSelectRef.current = onSelect;

  const placePin = (L, map, lat, lng, pan = false) => {
    const pos = [lat, lng];
    if (!markerRef.current) {
      markerRef.current = L.marker(pos).addTo(map);
      markerRef.current.bindPopup('Pinned Worksite (100 m geofence)');
    } else {
      markerRef.current.setLatLng(pos);
    }

    if (!circleRef.current) {
      circleRef.current = L.circle(pos, {
        color: '#9a0002',
        fillColor: '#9a0002',
        fillOpacity: 0.18,
        radius: 100,
      }).addTo(map);
    } else {
      circleRef.current.setLatLng(pos);
    }

    if (pan) {
      map.setView(pos, Math.max(map.getZoom(), 17));
    }
  };

  useEffect(() => {
    let cancelled = false;
    loadLeaflet()
      .then((L) => {
        if (cancelled || !containerRef.current || mapRef.current) return;

        const hasCoords = Number.isFinite(Number(latitude)) && Number.isFinite(Number(longitude))
          && String(latitude).trim() !== '' && String(longitude).trim() !== '';
        const initialCenter = hasCoords ? [Number(latitude), Number(longitude)] : DEFAULT_CENTER;

        const map = L.map(containerRef.current).setView(initialCenter, hasCoords ? 17 : 13);
        L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
          maxZoom: 19,
          attribution: '&copy; OpenStreetMap contributors',
        }).addTo(map);

        if (hasCoords) {
          placePin(L, map, Number(latitude), Number(longitude), false);
        }

        if (!readOnly) map.on('click', (e) => {
          const lat = Number(e.latlng.lat.toFixed(6));
          const lng = Number(e.latlng.lng.toFixed(6));
          placePin(L, map, lat, lng, false);
          if (onSelectRef.current) {
            onSelectRef.current(lat, lng);
          }
        });

        mapRef.current = map;
      })
      .catch((err) => {
        if (!cancelled) setMapError(err.message);
      });

    return () => {
      cancelled = true;
      if (mapRef.current) {
        mapRef.current.remove();
        mapRef.current = null;
        markerRef.current = null;
        circleRef.current = null;
      }
    };
  }, []);

  // Sync manual coordinate input changes to the map pin
  useEffect(() => {
    const map = mapRef.current;
    const L = window.L;
    if (!map || !L) return;
    const lat = Number(latitude);
    const lng = Number(longitude);
    if (String(latitude).trim() !== '' && String(longitude).trim() !== ''
        && Number.isFinite(lat) && Number.isFinite(lng)
        && lat >= -90 && lat <= 90 && lng >= -180 && lng <= 180) {
      placePin(L, map, lat, lng, true);
    }
  }, [latitude, longitude]);

  const handleSearch = async () => {
    if (readOnly) return;
    const q = searchQuery.trim();
    if (!q) return;
    setSearching(true);
    setMapError('');
    try {
      const res = await fetch(
        `https://nominatim.openstreetmap.org/search?format=json&limit=1&q=${encodeURIComponent(q)}`
      );
      const data = await res.json();
      if (!Array.isArray(data) || data.length === 0) {
        setMapError('Place not found. Try a broader name (e.g., "Morgan Tower Phnom Penh") or click directly on the map.');
        return;
      }
      const lat = Number(Number(data[0].lat).toFixed(6));
      const lng = Number(Number(data[0].lon).toFixed(6));
      if (mapRef.current && window.L) {
        placePin(window.L, mapRef.current, lat, lng, true);
      }
      if (onSelectRef.current) {
        onSelectRef.current(lat, lng);
      }
    } catch {
      setMapError('Search failed. Click directly on the map or enter coordinates manually.');
    } finally {
      setSearching(false);
    }
  };

  const handleUseMyLocation = () => {
    if (readOnly) return;
    if (!navigator.geolocation) {
      setMapError('Geolocation is not supported by this browser.');
      return;
    }
    setLocating(true);
    setMapError('');
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const lat = Number(pos.coords.latitude.toFixed(6));
        const lng = Number(pos.coords.longitude.toFixed(6));
        const acc = Math.round(pos.coords.accuracy || 0);
        if (mapRef.current && window.L) {
          placePin(window.L, mapRef.current, lat, lng, true);
        }
        if (onSelectRef.current) {
          onSelectRef.current(lat, lng);
        }
        if (acc > 100) {
          setMapError(`Browser reported an approximate IP/Wi-Fi location (±${acc} m). Search for your building or click the exact spot on the map.`);
        }
        setLocating(false);
      },
      () => {
        setMapError('Could not read your GPS location. Search for a place or click directly on the map.');
        setLocating(false);
      },
      { enableHighAccuracy: true, maximumAge: 0, timeout: 10000 }
    );
  };

  return (
    <div className="space-y-2">
      <div className="flex gap-2">
        <input
          type="text"
          className="flex-1 rounded-lg border px-3 py-1.5 text-xs"
          placeholder="Search place (e.g., Morgan Tower Phnom Penh)"
          value={searchQuery}
          onChange={(e) => setSearchQuery(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault();
              handleSearch();
            }
          }}
        />
        <button
          type="button"
          onClick={handleSearch}
          disabled={searching}
          className="rounded-lg px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
          style={{ background: '#9a0002' }}
        >
          {searching ? '...' : 'Search'}
        </button>
      </div>

      <div className="flex items-center justify-between gap-2">
        <span className="text-xs font-semibold" style={{ color: '#8b7355' }}>
          {readOnly ? 'Worksite map (100 m geofence)' : 'Click on the map to pin the Main Office (red circle = 100 m geofence)'}
        </span>
        <button
          type="button"
          onClick={handleUseMyLocation}
          disabled={locating}
          className="rounded-lg border px-2.5 py-1 text-xs font-semibold cursor-pointer hover:bg-black/5"
          style={{ borderColor: '#d6c5b3', color: '#9a0002' }}
        >
          {locating ? 'Locating...' : 'Pin My Location'}
        </button>
      </div>

      {mapError && (
        <p className="text-xs text-red-700">{mapError}</p>
      )}

      <div
        ref={containerRef}
        className="w-full overflow-hidden rounded-xl border"
        style={{ height: '240px', borderColor: '#e8ddd0', zIndex: 1 }}
      />
    </div>
  );
}
