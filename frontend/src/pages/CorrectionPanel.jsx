import React, { useCallback, useEffect, useState } from 'react';
import api from '../services/api';

const field = 'flex flex-col gap-1 text-xs font-semibold text-[#63483a]';
const input = 'rounded-lg border border-[#d8c6b7] bg-white px-3 py-2 text-sm font-normal';
const button = 'rounded-lg bg-[#9a0002] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50';
const shift = (start, end) => start ? start.replace('T', ' ').slice(0, 16) + ' → ' + (end ? end.replace('T', ' ').slice(0, 16) : 'open') : 'No shift';

export default function CorrectionPanel({ review = false, readOnly = false, siteId }) {
  const scope = React.useMemo(() => siteId ? { headers: { 'X-Worksite-Id': String(siteId) } } : {}, [siteId]);
  const base = review ? '/super-admin/corrections' : '/admin/attendance/corrections';
  const [rows, setRows] = useState([]);
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);

  const refresh = useCallback(async () => {
    try { setRows((await api.get(base, scope)).data || []); }
    catch (err) { setMessage(err.message); }
  }, [base, scope]);
  useEffect(() => { refresh(); }, [refresh]);

  async function send(path, payload, form) {
    if (readOnly) return;
    setBusy(true);
    try {
      await api.post(base + path, payload, scope);
      form?.reset();
      setMessage(form ? 'Sent for Super Admin review. Attendance remains unchanged.' : 'Decision recorded.');
      await refresh();
    } catch (err) { setMessage(err.message); }
    finally { setBusy(false); }
  }

  async function reviewEmployeeSubmission(id, action) {
    if (readOnly) return;
    const note = action === 'reject'
      ? window.prompt('Enter a rejection explanation for the employee:')
      : window.prompt('Optional site HR note before forwarding to Super Admin:', '');
    if (action === 'reject' && (!note || !note.trim())) return;
    await send(`/${id}/review`, { action, note: note || '' });
  }

  return <section id="correction-panel" className="mb-6 rounded-2xl bg-[#fffbf7] p-5 text-[#3d2b1f] shadow-sm">
    <div className="flex items-center justify-between gap-3">
      <h3 className="text-lg font-bold">Attendance corrections</h3>
      <button className="text-sm font-semibold text-[#9a0002]" onClick={refresh}>Refresh</button>
    </div>
    {!review && <form className="my-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-5"
      onSubmit={event => {
        event.preventDefault();
        const raw = Object.fromEntries(new FormData(event.currentTarget));
        if (!raw.endDate) raw.endDate = raw.date;
        if (!raw.returnTime) delete raw.returnTime;
        send('', raw, event.currentTarget);
      }}>
      <label className={field}>Employee number<input disabled={readOnly} required className={input} name="employeeId" /></label>
      <label className={field}>Start date<input disabled={readOnly} required className={input} type="date" name="date" /></label>
      <label className={field}>Start time<input disabled={readOnly} required className={input} type="time" name="start" /></label>
      <label className={field}>Missing lunch return (optional)<input disabled={readOnly} className={input} type="time" name="returnTime" /></label>
      <label className={field}>End date (overnight ok)<input disabled={readOnly} className={input} type="date" name="endDate" /></label>
      <label className={field}>End time<input disabled={readOnly} required className={input} type="time" name="end" /></label>
      <label className={field + ' sm:col-span-2 lg:col-span-4'}>Reason<input disabled={readOnly} required className={input} name="reason" maxLength={255} /></label>
      <button disabled={readOnly || busy} className={button + ' self-end'}>Request correction</button>
    </form>}
    {message && <p role="status" className="text-sm font-medium text-[#63483a]">{message}</p>}
    <div className="mt-3 max-h-80 overflow-auto">
      {!rows.length && <p className="text-sm text-[#735c49]">No correction requests.</p>}
      {rows.map(row => <article key={row.id} className="border-t border-[#e8dcd1] py-3 text-sm">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <strong>{row.employeeId || `Case #${row.id}`} / {row.workday || row.afterIn?.slice(0, 10)} / Site {row.siteId}</strong>
          <span className="rounded-full bg-[#f4e5df] px-2.5 py-0.5 text-xs font-semibold text-[#7a1c1c]">
            {row.stageLabel || row.status}
          </span>
        </div>
        {!readOnly && <>
        <p className="mt-1">{shift(row.beforeIn, row.beforeOut)} &rarr; {shift(row.afterIn, row.afterOut)}{row.returnTime && " · Lunch return " + row.returnTime.slice(11, 16)}</p>
        <p className="text-[#4b382c]">{row.reason}</p>
        {row.decisionNote && <p className="text-xs text-[#9a0002]">Decision note: {row.decisionNote}</p>}
        <p className="text-xs text-[#735c49]">
          Requested by #{row.requesterId} ({row.requesterRole || 'HR'}) on {new Date(row.requestedAt).toLocaleString()}
          {row.hrReviewedAt && ` · Site HR #${row.hrReviewerId} reviewed`}
          {row.decidedAt && ` · Decided by #${row.deciderId} on ${new Date(row.decidedAt).toLocaleString()}`}
        </p>
        </>}
        {!review && row.status === 'SUBMITTED_TO_HR' && !readOnly && (
          <div className="mt-2 flex gap-3">
            <button disabled={busy} className={button} onClick={() => reviewEmployeeSubmission(row.id, 'forward')}>
              Forward to Super Admin
            </button>
            <button disabled={busy} className="px-3 text-sm font-semibold text-[#9a0002]" onClick={() => reviewEmployeeSubmission(row.id, 'reject')}>
              Reject
            </button>
          </div>
        )}
        {review && row.status === 'PENDING' && !readOnly && (
          <div className="mt-2 flex gap-3">
            <button disabled={busy} className={button} onClick={() => send('/' + row.id + '/approve', {})}>Approve</button>
            <button disabled={busy} className="px-3 text-sm font-semibold text-[#9a0002]" onClick={() => {
              const note = window.prompt('Optional rejection explanation:', '');
              send('/' + row.id + '/reject', { note: note || '' });
            }}>Reject</button>
          </div>
        )}
      </article>)}
    </div>
  </section>;
}
