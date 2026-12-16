import React, { useEffect, useState, useCallback } from 'react';
import api from '../services/api';
import { captureFreshLocation } from '../services/locationHelper';

// Keep the attendance credential only in this Mini App instance. Share a single
// exchange promise across duplicate React mounts and concurrent status requests.
let exchange;
async function attendanceHeaders() {
  if (!exchange) exchange = (async () => {
    if (!window.Telegram?.WebApp) {
      await new Promise((resolve, reject) => {
        const sdk = document.createElement('script');
        sdk.src = 'https://telegram.org/js/telegram-web-app.js';
        sdk.onload = resolve;
        sdk.onerror = () => reject(new Error('Unable to load Telegram. Reopen the Mini App.'));
        document.head.appendChild(sdk);
      });
    }
    const app = window.Telegram?.WebApp;
    if (!app?.initData) throw new Error('Open attendance from your Telegram bot menu.');
    app.ready();
    const { data } = await api.post('/telegram/mini-app/session', {}, {
      headers: { 'X-Telegram-Init-Data': app.initData }
    });
    return { 'X-Telegram-Session': data.session };
  })().catch((err) => {
    exchange = null;
    throw err;
  });
  return exchange;
}

/**
 * Telegram Mini App attendance screen.
 * Sends Telegram WebApp initData to the backend for cryptographic HMAC-SHA256 verification.
 * Requests a fresh phone location on every attendance tap and confirms success only after persistence.
 */
export default function TelegramMiniAppPage() {

  const [statusData, setStatusData] = useState(null);
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  const loadStatus = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const { data } = await api.get('/telegram/mini-app/status', {
        headers: await attendanceHeaders(),
      });
      setStatusData(data);
    } catch (err) {
      setError(err.message || 'Unable to verify Telegram session. Open this page from the HR_System Telegram bot.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadStatus();
  }, [loadStatus]);

  const handleAttendanceTap = async (action) => {
    if (submitting) return;
    setSubmitting(true);
    setMessage('');
    setError('');
    try {
      // Request a fresh GPS reading on every tap (maximumAge: 0)
      const locationPayload = await captureFreshLocation();
      const endpoint = action === 'in' ? '/telegram/mini-app/clock-in' : '/telegram/mini-app/clock-out';
      const { data } = await api.post(endpoint, locationPayload, {
        headers: await attendanceHeaders(),
      });
      // Confirm success ONLY after persisted backend response
      setMessage(
        action === 'in'
          ? `Checked in at ${data.checkInWorksiteName} (${data.checkInDistanceMeters} m).`
          : `Checked out at ${data.checkOutWorksiteName} (${data.checkOutDistanceMeters} m).`
      );
      await loadStatus();
    } catch (err) {
      if (err?.status === 401 || err?.status === 403) {
        exchange = null;
      }
      setError(err.message || 'Attendance action failed. Please retry.');
    } finally {
      setSubmitting(false);
    }
  };

  if (loading) {
    return (
      <div className="flex min-h-screen items-center justify-center p-6" style={{ background: '#efe6dd' }}>
        <p className="text-sm font-semibold" style={{ color: '#3d2b1f' }}>Verifying Telegram session...</p>
      </div>
    );
  }

  const today = statusData?.today;
  const canClockIn = statusData?.worksiteAssigned && !today?.clockInTime;
  const canClockOut = statusData?.worksiteAssigned && Boolean(today?.clockInTime) && !today?.clockOutTime;

  return (
    <div className="flex min-h-screen items-center justify-center p-4" style={{ background: '#efe6dd' }}>
      <div className="w-full max-w-md rounded-2xl p-6 shadow-lg space-y-4" style={{ background: '#fffbf7' }}>
        <h1 className="text-xl font-bold" style={{ color: '#3d2b1f' }}>HR_System Telegram Attendance</h1>

        {statusData?.employee && (
          <div className="rounded-xl p-3 text-xs space-y-1" style={{ background: '#f5efe8', color: '#5c4033' }}>
            <p className="font-semibold text-sm" style={{ color: '#3d2b1f' }}>
              {statusData.employee.firstName} {statusData.employee.lastName}
            </p>
            <p>
              Assigned Worksite:{' '}
              <strong>{statusData.employee.worksite?.name || 'Unassigned'}</strong>
            </p>
          </div>
        )}

        {statusData?.worksiteNotice && (
          <div className="rounded-xl border border-amber-300 bg-amber-50 p-3 text-xs text-amber-900">
            {statusData.worksiteNotice}
          </div>
        )}

        {message && (
          <div className="rounded-xl border border-green-300 bg-green-50 p-3 text-xs text-green-800">
            {message}
          </div>
        )}

        {error && (
          <div className="rounded-xl border border-red-300 bg-red-50 p-3 text-xs text-red-800 space-y-2">
            <p>{error}</p>
            <button
              type="button"
              onClick={() => handleAttendanceTap(canClockOut ? 'out' : 'in')}
              disabled={submitting || (!canClockIn && !canClockOut)}
              className="rounded-lg bg-red-700 px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
            >
              Retry Location &amp; Action
            </button>
          </div>
        )}

        <div className="flex gap-3">
          <button
            type="button"
            disabled={!canClockIn || submitting}
            onClick={() => handleAttendanceTap('in')}
            className="flex-1 rounded-xl py-3 text-sm font-semibold text-white disabled:opacity-40 cursor-pointer"
            style={{ background: '#16a34a' }}
          >
            {submitting ? 'Checking...' : 'Check In'}
          </button>
          <button
            type="button"
            disabled={!canClockOut || submitting}
            onClick={() => handleAttendanceTap('out')}
            className="flex-1 rounded-xl py-3 text-sm font-semibold text-white disabled:opacity-40 cursor-pointer"
            style={{ background: '#9a0002' }}
          >
            {submitting ? 'Checking...' : 'Check Out'}
          </button>
        </div>
      </div>
    </div>
  );
}
