/**
 * Captures a fresh high-accuracy GPS reading on every attendance tap.
 * Never reuses cached readings (maximumAge: 0) and surfaces clear retryable errors
 * for denied permission, unavailable location, timeout, and poor accuracy.
 */
export function generateIdempotencyKey() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `att-${Date.now()}-${Math.random().toString(36).slice(2, 12)}`;
}

export function captureFreshLocation({ timeoutMs = 15000 } = {}) {
  return new Promise((resolve, reject) => {
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      const err = new Error('Location services are unavailable on this device or browser.');
      err.code = 'LOCATION_UNAVAILABLE';
      reject(err);
      return;
    }

    navigator.geolocation.getCurrentPosition(
      (position) => {
        const { latitude, longitude, accuracy } = position.coords;
        if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) {
          const err = new Error('Received invalid location coordinates. Please retry.');
          err.code = 'LOCATION_INVALID';
          reject(err);
          return;
        }
        if (!Number.isFinite(accuracy) || accuracy < 0 || accuracy > 100) {
          const err = new Error(
            Number.isFinite(accuracy) && accuracy > 100
              ? `${Math.ceil(accuracy)}\u00a0m exceeds the 100\u00a0m limit. Try again outdoors.`
              : 'Your phone could not measure accuracy. Move outdoors and try again.'
          );
          err.code = 'POOR_ACCURACY';
          reject(err);
          return;
        }

        if (!Number.isFinite(position.timestamp) || position.timestamp <= 0) {
          reject(new Error('Your device did not report when it captured this location. Please retry.'));
          return;
        }
        resolve({
          latitude,
          longitude,
          accuracyMeters: accuracy,
          capturedAt: new Date(position.timestamp).toISOString(),
          idempotencyKey: generateIdempotencyKey(),
        });
      },
      (geoErr) => {
        let message = 'Unable to determine your current location. Please check GPS settings and tap Retry.';
        let code = 'LOCATION_UNAVAILABLE';
        if (geoErr?.code === 1) {
          code = 'PERMISSION_DENIED';
          message = 'Location permission was denied. Enable location access for this site/app in your phone settings and tap Retry.';
        } else if (geoErr?.code === 2) {
          code = 'LOCATION_UNAVAILABLE';
          message = 'Current location is unavailable. Turn on GPS/Location Services and tap Retry.';
        } else if (geoErr?.code === 3) {
          code = 'LOCATION_TIMEOUT';
          message = 'Location request timed out. Move near a window or outdoors and tap Retry.';
        }
        const err = new Error(message);
        err.code = code;
        reject(err);
      },
      {
        enableHighAccuracy: true,
        maximumAge: 0,
        timeout: timeoutMs,
      }
    );
  });
}
