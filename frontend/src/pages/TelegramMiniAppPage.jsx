import React, { useEffect, useState, useCallback } from 'react';
import api from '../services/api';
import { captureFreshLocation } from '../services/locationHelper';
import { BadgeCheck, Eye, EyeOff } from 'lucide-react';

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
    if (data.loginRequired) return { account: data.account };
    return { 'X-Telegram-Session': data.session };
  })().catch((err) => {
    exchange = null;
    throw err;
  });
  return exchange;
}

function EmployeeSignIn({ account, onSignedIn }) {
  const [busy, setBusy] = useState(false);
  const [visible, setVisible] = useState(false);
  const [error, setError] = useState('');

  async function signIn(event) {
    event.preventDefault();
    if (busy) return;
    const fields = event.currentTarget.elements;
    setBusy(true);
    setError('');
    try {
      const { data } = await api.post('/telegram/mini-app/login', {
        username: fields.username.value.trim(),
        password: fields.password.value,
      }, { headers: { 'X-Telegram-Init-Data': window.Telegram.WebApp.initData } });
      onSignedIn(data.session);
    } catch (err) {
      setError(err.data?.error || 'Could not sign in. Check your connection and try again.');
    } finally {
      fields.password.value = '';
      setVisible(false);
      setBusy(false);
    }
  }

  const input = 'w-full rounded-xl border border-[#cbbcaf] bg-white px-3 py-3 text-base focus:outline-none focus:ring-2 focus:ring-[#9a0002]';
  return (
    <main className="flex min-h-screen items-center justify-center bg-[#efe6dd] p-4 text-[#3d2b1f]">
      <section className="w-full max-w-sm overflow-hidden rounded-2xl bg-[#fffbf7] shadow-md">
        <div className="flex items-center gap-2 bg-[#9a0002] px-5 py-4 text-sm font-bold text-white">
          <BadgeCheck size={22} aria-hidden="true" /> HR System · Attendance
        </div>
        <form method="post" onSubmit={signIn} className="space-y-5 p-5">
          <div>
            <h1 className="text-2xl font-bold tracking-tight">Employee sign-in</h1>
            <p className="mt-2 break-words text-sm leading-5">Connect <strong>{account}</strong> to your HR account. You’ll stay connected until you send /logout.</p>
          </div>
          <div>
            <label className="mb-1.5 block text-sm font-semibold" htmlFor="tg-username">Work email or employee ID</label>
            <input id="tg-username" name="username" autoComplete="username" autoCapitalize="none"
              spellCheck={false} autoCorrect="off" className={input} maxLength={255} required />
          </div>
          <div>
            <label className="mb-1.5 block text-sm font-semibold" htmlFor="tg-password">Password</label>
            <div className="relative">
              <input id="tg-password" name="password" type={visible ? 'text' : 'password'}
                autoComplete="current-password" className={input + ' pr-12'} required maxLength={1024} />
              <button type="button" aria-label={visible ? 'Hide password' : 'Show password'}
                className="absolute inset-y-0 right-0 flex w-12 items-center justify-center rounded-xl"
                onClick={() => setVisible(!visible)}>
                {visible ? <EyeOff size={19} /> : <Eye size={19} />}
              </button>
            </div>
          </div>
          {error && <p role="alert" className="text-sm font-medium text-[#9a0002]">{error}</p>}
          <button className="w-full rounded-xl bg-[#9a0002] py-3 font-semibold text-white disabled:opacity-60"
            type="submit" disabled={busy}>{busy ? 'Signing in…' : 'Sign in and connect'}</button>
          <p className="text-center text-xs text-[#654f40]">Your password stays out of Telegram chat.</p>
        </form>
      </section>
    </main>
  );
}

/**
 * Telegram Mini App attendance screen.
 * Sends Telegram WebApp initData to the backend for cryptographic HMAC-SHA256 verification.
 * Requests a fresh phone location on every attendance tap and confirms success only after persistence.
 */
export default function TelegramMiniAppPage() {

  const [statusData, setStatusData] = useState(null);
  const [account, setAccount] = useState('');
  const [loading, setLoading] = useState(true);
  const [submitting, setSubmitting] = useState(false);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  const loadStatus = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const headers = await attendanceHeaders();
      if (headers.account) {
        setAccount(headers.account);
        return;
      }
      const { data } = await api.get('/telegram/mini-app/status', { headers });
      setStatusData(data);
    } catch (err) {
      setStatusData(null);
      setError(err.status >= 500
        ? 'HR System is temporarily unavailable. Please try again.'
        : err.message || 'Unable to verify this Telegram session.');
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
        setStatusData(null);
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

  if (account) {
    return <EmployeeSignIn account={account} onSignedIn={(session) => {
      exchange = Promise.resolve({ 'X-Telegram-Session': session });
      setAccount('');
      loadStatus();
    }} />;
  }

  if (!statusData) {
    return (
      <main className="flex min-h-screen items-center justify-center bg-[#efe6dd] p-4 text-[#3d2b1f]">
        <section className="w-full max-w-sm space-y-4 rounded-2xl bg-[#fffbf7] p-5 shadow-md">
          <h1 className="text-xl font-bold">Telegram sign-in</h1>
          <p role="alert" className="text-sm text-[#9a0002]">{error}</p>
          {message && <p role="status" className="text-sm">{message}</p>}
          <button type="button" onClick={loadStatus}
            className="w-full rounded-xl bg-[#9a0002] py-3 font-semibold text-white">
            Retry sign-in
          </button>
          <p className="text-sm">If this continues, close this window and send <strong>/login</strong> in the bot chat.</p>
        </section>
      </main>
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
