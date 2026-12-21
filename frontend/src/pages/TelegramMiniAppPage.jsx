import React, { useEffect, useState, useCallback } from 'react';
import api from '../services/api';
import { BadgeCheck, Eye, EyeOff, RefreshCw } from 'lucide-react';

// React StrictMode can mount twice. Exchange a signed launch only once.
let exchange;
async function checkLogin() {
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
    if (!app?.initData) throw new Error('Send /login in the Telegram bot to open this form.');
    app.ready();
    const { data } = await api.post('/telegram/mini-app/session', {}, {
      headers: { 'X-Telegram-Init-Data': app.initData }
    });
    return data;
  })().catch((err) => {
    exchange = null;
    throw err;
  });
  return exchange;
}

function EmployeeSignIn({ account, demo, onSignedIn }) {
  const [busy, setBusy] = useState(false);
  const [visible, setVisible] = useState(false);
  const [error, setError] = useState('');

  function fillDemo(event) {
    const form = event.currentTarget.form;
    setVisible(false);
    setError('');
    form.elements.username.value = demo.username;
    form.elements.password.value = demo.password;
    form.querySelector('[type="submit"]').focus();
  }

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
      if (data.linked || data.session) onSignedIn();
      else setError('Sign-in was not confirmed. Send /login to try again.');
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
          <BadgeCheck size={22} aria-hidden="true" /> HR System · Telegram
        </div>
        <form method="post" onSubmit={signIn} className="space-y-4 p-5">
          <div>
            <h1 className="text-2xl font-bold tracking-tight">Employee sign-in</h1>
            <p className="mt-2 break-words text-sm leading-5">Connect <strong>{account}</strong> to HR, then return to the bot for attendance.</p>
          </div>
          {demo?.username && demo?.password && (
            <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[#ead6c9] bg-[#fcf3ed] p-3">
              <div className="min-w-0">
                <p className="text-sm font-semibold">Demo employee</p>
                <p className="text-[13px] leading-5 text-[#654f40] [overflow-wrap:anywhere]">{demo.username}</p>
              </div>
              <button type="button" disabled={busy} onClick={fillDemo}
                className="min-h-[44px] rounded-xl bg-[#f4dfd7] px-4 text-sm font-semibold text-[#900002] hover:bg-[#efd0c5] focus-visible:outline-2 focus-visible:outline-[#9a0002] disabled:opacity-60">
                Fill in
              </button>
            </div>
          )}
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

function closeLogin() {
  try {
    window.Telegram?.WebApp?.close?.();
  } catch {
    // The return instructions remain visible in clients that cannot close automatically.
  }
}

function formatTime(isoLocal) {
  if (!isoLocal) return '—';
  return String(isoLocal).replace('T', ' ').slice(0, 16);
}

function newIdemKey() {
  return 'tg-corr-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10);
}

function AttendanceReceiptView({ receipt, statusToken, onRefresh, refreshing, statusError }) {
  const [tab, setTab] = useState('receipt');
  const [history, setHistory] = useState([]);
  const [corrections, setCorrections] = useState([]);
  const [loadingTab, setLoadingTab] = useState(false);
  const [tabError, setTabError] = useState('');
  const [corrMsg, setCorrMsg] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [selectedShift, setSelectedShift] = useState(null);
  const [idemKey, setIdemKey] = useState(newIdemKey);

  const authHeaders = { headers: { 'X-Telegram-Status-Token': statusToken } };

  const loadHistory = useCallback(async () => {
    if (!statusToken) return;
    setLoadingTab(true);
    setTabError('');
    try {
      const { data } = await api.get('/telegram/mini-app/history', authHeaders);
      setHistory(data || []);
    } catch (err) {
      setTabError(err.data?.error || err.message || 'Unable to load attendance history.');
    } finally {
      setLoadingTab(false);
    }
  }, [statusToken]);

  const loadCorrections = useCallback(async () => {
    if (!statusToken) return;
    setLoadingTab(true);
    setTabError('');
    try {
      const { data } = await api.get('/telegram/mini-app/corrections', authHeaders);
      setCorrections(data || []);
    } catch (err) {
      setTabError(err.data?.error || err.message || 'Unable to load correction requests.');
    } finally {
      setLoadingTab(false);
    }
  }, [statusToken]);

  function openTab(next) {
    setTab(next);
    setTabError('');
    setCorrMsg('');
    if (next === 'history') loadHistory();
    if (next === 'corrections') loadCorrections();
  }

  async function submitCorrection(event) {
    event.preventDefault();
    if (!statusToken || submitting) return;
    const form = event.currentTarget;
    const raw = Object.fromEntries(new FormData(form));
    setSubmitting(true);
    setTabError('');
    setCorrMsg('');
    try {
      const payload = {
        attendanceId: selectedShift?.id || null,
        workday: raw.workday,
        start: raw.start,
        endDate: raw.endDate || raw.workday,
        end: raw.end,
        reason: raw.reason.trim(),
        idempotencyKey: idemKey,
      };
      await api.post('/telegram/mini-app/corrections', payload, authHeaders);
      setIdemKey(newIdemKey());
      setSelectedShift(null);
      form.reset();
      setCorrMsg('Submitted to site HR. Attendance stays unchanged until approved.');
      await loadCorrections();
    } catch (err) {
      // Keep idemKey so retrying after a lost response resolves to one request
      setTabError(err.data?.error || err.message || 'Unable to confirm submission. Tap Submit again to safely retry.');
    } finally {
      setSubmitting(false);
    }
  }

  const stateLabel = receipt.awaitingReturn ? 'On lunch break' : receipt.state === 'CHECKED_IN'
    ? 'Checked in (open shift)'
    : receipt.state === 'CHECKED_OUT'
      ? 'Checked out'
      : 'No history yet';
  const badgeStyle = receipt.state === 'CHECKED_IN'
    ? 'bg-[#dcfce7] text-[#15803d]'
    : receipt.state === 'CHECKED_OUT'
      ? 'bg-[#e0f2fe] text-[#0369a1]'
      : 'bg-[#f3ebe4] text-[#654f40]';
  const fieldCls = 'w-full rounded-lg border border-[#cbbcaf] bg-white px-2.5 py-2 text-sm';

  return (
    <main className="flex min-h-screen items-center justify-center bg-[#efe6dd] p-4 text-[#3d2b1f]">
      <section className="w-full max-w-sm overflow-hidden rounded-2xl bg-[#fffbf7] shadow-md">
        <div className="flex items-center justify-between bg-[#9a0002] px-5 py-4 text-sm font-bold text-white">
          <span className="flex items-center gap-2"><BadgeCheck size={20} aria-hidden="true" /> Attendance receipt</span>
          <span className="text-xs font-normal opacity-90">{receipt.worksiteTimezone || 'Local time'}</span>
        </div>

        {statusToken && (
          <div className="grid grid-cols-3 border-b border-[#ead6c9] bg-[#fcf8f5] text-xs font-semibold">
            {[['receipt', 'Receipt'], ['history', 'History'], ['corrections', 'Corrections']].map(([key, label]) => (
              <button key={key} type="button" onClick={() => openTab(key)}
                className={`py-2.5 ${tab === key ? 'border-b-2 border-[#9a0002] text-[#9a0002]' : 'text-[#654f40]'}`}>
                {label}
              </button>
            ))}
          </div>
        )}

        <div className="space-y-4 p-5">
          {tab === 'receipt' && (
            <>
              <div className="flex items-center justify-between gap-2">
                <span className={`inline-flex rounded-full px-3 py-1 text-xs font-semibold ${badgeStyle}`}>
                  {stateLabel}
                </span>
                {receipt.overdue && (
                  <span className="inline-flex rounded-full bg-[#fee2e2] px-2.5 py-1 text-xs font-semibold text-[#b91c1c]">
                    Overdue checkout
                  </span>
                )}
              </div>

              {receipt.state === 'NO_HISTORY' ? (
                <p role="status" className="text-sm text-[#654f40]">{receipt.message || 'No attendance recorded yet.'}</p>
              ) : (
                <dl className="space-y-2 rounded-xl border border-[#ead6c9] bg-[#fcf8f5] p-3.5 text-sm">
                  <div className="flex justify-between gap-2">
                    <dt className="text-[#654f40]">Latest action</dt>
                    <dd className="font-semibold">{receipt.latestAction === 'CLOCK_OUT' ? 'Check out' : 'Check in'}</dd>
                  </div>
                  <div className="flex justify-between gap-2">
                    <dt className="text-[#654f40]">Workday</dt>
                    <dd className="font-semibold">{receipt.workday || '—'}</dd>
                  </div>
                  <div className="flex justify-between gap-2">
                    <dt className="text-[#654f40]">Recorded time</dt>
                    <dd className="font-semibold">{formatTime(receipt.recordedAt)}</dd>
                  </div>
                  <div className="flex justify-between gap-2">
                    <dt className="text-[#654f40]">Worksite</dt>
                    <dd className="font-semibold text-right">{receipt.worksite || '—'}</dd>
                  </div>
                </dl>
              )}

              {statusError && (
                <p role="alert" className="rounded-lg bg-[#fee2e2] px-3 py-2 text-xs font-medium text-[#9a0002]">
                  {statusError}
                </p>
              )}

              {statusToken && (
                <button type="button" disabled={refreshing} onClick={onRefresh}
                  className="flex w-full items-center justify-center gap-2 rounded-xl border border-[#9a0002] bg-white py-2.5 text-sm font-semibold text-[#9a0002] disabled:opacity-60">
                  <RefreshCw size={15} className={refreshing ? 'animate-spin' : ''} />
                  {refreshing ? 'Checking status…' : 'Check status'}
                </button>
              )}
            </>
          )}

          {tab === 'history' && (
            <div className="space-y-3">
              <div className="flex items-center justify-between">
                <h2 className="text-sm font-bold">My attendance history</h2>
                <button type="button" onClick={loadHistory} className="text-xs font-semibold text-[#9a0002]">Refresh</button>
              </div>
              {tabError && <p role="alert" className="text-xs text-[#9a0002]">{tabError}</p>}
              {loadingTab ? <p className="text-xs text-[#654f40]">Loading…</p> : !history.length ? (
                <p className="text-xs text-[#654f40]">No attendance records yet.</p>
              ) : (
                <div className="max-h-64 space-y-2 overflow-auto">
                  {history.map(row => (
                    <article key={row.id} className="rounded-xl border border-[#ead6c9] bg-[#fcf8f5] p-3 text-xs">
                      <div className="flex items-center justify-between font-semibold">
                        <span>{row.date}</span>
                        <span>{row.checkInWorksiteName || '—'}</span>
                      </div>
                      <p className="mt-1 text-[#654f40]">
                        {formatTime(row.clockInTime)} &rarr; {row.clockOutTime ? formatTime(row.clockOutTime) : 'Open'}
                      </p>
                      <div className="mt-1.5 flex items-center justify-between">
                        <span>{row.correctionStatus ? `Correction: ${row.correctionStatus}` : row.status}</span>
                        <button type="button" onClick={() => { setSelectedShift(row); openTab('corrections'); }}
                          className="font-semibold text-[#9a0002] underline">
                          Report issue
                        </button>
                      </div>
                    </article>
                  ))}
                </div>
              )}
            </div>
          )}

          {tab === 'corrections' && (
            <div className="space-y-3">
              <h2 className="text-sm font-bold">
                {selectedShift ? `Correct shift (${selectedShift.date})` : 'Report incorrect or missing punch'}
              </h2>
              <form onSubmit={submitCorrection} className="space-y-2.5 text-xs">
                <label className="block">Workday
                  <input required type="date" name="workday" defaultValue={selectedShift?.date || ''} className={fieldCls} />
                </label>
                <div className="grid grid-cols-2 gap-2">
                  <label className="block">Start time<input required type="time" name="start" className={fieldCls} /></label>
                  <label className="block">End time<input required type="time" name="end" className={fieldCls} /></label>
                </div>
                <label className="block">End date (for overnight shifts)
                  <input type="date" name="endDate" defaultValue={selectedShift?.date || ''} className={fieldCls} />
                </label>
                <label className="block">Reason
                  <input required maxLength={255} name="reason" placeholder="Explain missing or wrong punch" className={fieldCls} />
                </label>
                {tabError && <p role="alert" className="text-xs font-medium text-[#9a0002]">{tabError}</p>}
                {corrMsg && <p role="status" className="text-xs font-medium text-[#15803d]">{corrMsg}</p>}
                <button type="submit" disabled={submitting}
                  className="w-full rounded-xl bg-[#9a0002] py-2.5 text-sm font-semibold text-white disabled:opacity-60">
                  {submitting ? 'Submitting…' : 'Submit correction'}
                </button>
              </form>
              <div className="max-h-40 space-y-2 overflow-auto border-t border-[#ead6c9] pt-2">
                {corrections.map(c => (
                  <div key={c.id} className="rounded-lg bg-[#fcf8f5] p-2 text-xs">
                    <div className="flex justify-between font-semibold">
                      <span>{c.workday}</span>
                      <span>{c.stageLabel || c.status}</span>
                    </div>
                    <p className="text-[#654f40]">{c.reason}</p>
                    {c.decisionNote && <p className="text-[#9a0002]">Decision: {c.decisionNote}</p>}
                  </div>
                ))}
              </div>
            </div>
          )}

          <button type="button" onClick={closeLogin}
            className="w-full rounded-xl bg-[#9a0002] py-3 font-semibold text-white">Return to bot</button>
          <p className="text-center text-xs text-[#654f40]">
            Use /checkin or /checkout with Live Location in the bot chat to record attendance.
          </p>
        </div>
      </section>
    </main>
  );
}

export default function TelegramMiniAppPage() {
  const [account, setAccount] = useState('');
  const [demo, setDemo] = useState(null);
  const [signedIn, setSignedIn] = useState(false);
  const [receipt, setReceipt] = useState(null);
  const [statusToken, setStatusToken] = useState('');
  const [refreshing, setRefreshing] = useState(false);
  const [statusError, setStatusError] = useState('');
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);

  const finish = useCallback(() => {
    setSignedIn(true);
    closeLogin();
  }, []);

  const refreshReceipt = useCallback(async () => {
    if (!statusToken || refreshing) return;
    setRefreshing(true);
    setStatusError('');
    try {
      const { data } = await api.get('/telegram/mini-app/status', {
        headers: { 'X-Telegram-Status-Token': statusToken }
      });
      setReceipt(data);
    } catch (err) {
      setStatusError(err.data?.error || err.message || 'Unable to confirm status. Reopen the Mini App and try again.');
    } finally {
      setRefreshing(false);
    }
  }, [statusToken, refreshing]);

  useEffect(() => {
    let active = true;
    checkLogin().then(data => {
      if (!active) return;
      if (data.loginRequired && data.account) {
        setAccount(data.account);
        setDemo(data.demo);
      } else if (data.linked && data.receipt) {
        setSignedIn(true);
        setReceipt(data.receipt);
        setStatusToken(data.statusToken || '');
      } else if (data.linked || data.session) {
        finish();
      } else {
        setError('Unable to confirm sign-in. Send /login in the bot.');
      }
    }).catch(err => {
      if (active) setError(err.status >= 500 ? 'HR System is temporarily unavailable. Please try again.'
        : err.message || 'Unable to verify this Telegram session.');
    });
    return () => { active = false; };
  }, [attempt, finish]);

  if (account && !signedIn) return <EmployeeSignIn account={account} demo={demo} onSignedIn={finish} />;
  if (signedIn && receipt) {
    return (
      <AttendanceReceiptView
        receipt={receipt}
        statusToken={statusToken}
        onRefresh={refreshReceipt}
        refreshing={refreshing}
        statusError={statusError}
      />
    );
  }

  return (
    <main className="flex min-h-screen items-center justify-center bg-[#efe6dd] p-4 text-[#3d2b1f]">
      <section className="w-full max-w-sm space-y-4 rounded-2xl bg-[#fffbf7] p-5 shadow-md">
        <h1 className="text-xl font-bold">{signedIn ? 'You’re signed in' : 'Telegram sign-in'}</h1>
        {signedIn ? <>
          <p role="status" className="text-sm">Return to the bot chat for attendance. Send /start to show the menu.</p>
          <button type="button" onClick={closeLogin}
            className="w-full rounded-xl bg-[#9a0002] py-3 font-semibold text-white">Return to bot</button>
        </> : error ? <>
          <p role="alert" className="text-sm text-[#9a0002]">{error}</p>
          <button type="button" onClick={() => { setError(''); setAttempt(n => n + 1); }}
            className="w-full rounded-xl bg-[#9a0002] py-3 font-semibold text-white">Retry sign-in</button>
          <p className="text-sm">If this continues, close this window and send <strong>/login</strong> in the bot chat.</p>
        </> : <p role="status">Verifying your Telegram account…</p>}
      </section>
    </main>
  );
}
