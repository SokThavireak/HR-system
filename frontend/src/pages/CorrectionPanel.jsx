import React, { useCallback, useEffect, useState } from 'react';
import api from '../services/api';

const field = 'flex flex-col gap-1 text-xs font-semibold text-[#63483a]';
const input = 'rounded-lg border border-[#d8c6b7] bg-white px-3 py-2 text-sm font-normal';
const button = 'rounded-lg bg-[#9a0002] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50';
const shift = (start, end) => start ? start.slice(11,16) + ' to ' + (end?.slice(11,16) || 'open') : 'No shift';

export default function CorrectionPanel({ review = false, readOnly = false }) {
  const base = review ? '/super-admin/corrections' : '/admin/attendance/corrections';
  const [rows, setRows] = useState([]);
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const refresh = useCallback(async () => {
    try { setRows((await api.get(base)).data); }
    catch (err) { setMessage(err.message); }
  }, [base]);
  useEffect(() => { refresh(); }, [refresh]);

  async function send(path, form) {
    if (readOnly) return;
    setBusy(true);
    try {
      await api.post(base + path, form ? Object.fromEntries(new FormData(form)) : {});
      form?.reset();
      setMessage(form ? 'Sent for Super Admin review. Attendance remains unchanged.' : 'Decision recorded.');
      await refresh();
    } catch (err) { setMessage(err.message); }
    finally { setBusy(false); }
  }

  return <section className="mb-6 rounded-2xl bg-[#fffbf7] p-5 text-[#3d2b1f]">
    <div className="flex items-center justify-between gap-3">
      <h3 className="text-lg font-bold">Attendance corrections</h3>
      <button className="text-sm font-semibold text-[#9a0002]" onClick={refresh}>Refresh</button>
    </div>
    {!review && <form className="my-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4"
      onSubmit={event => { event.preventDefault(); send('', event.currentTarget); }}>
      <label className={field}>Employee number<input disabled={readOnly} required className={input} name="employeeId" /></label>
      <label className={field}>Shift date<input disabled={readOnly} required className={input} type="date" name="date" /></label>
      <label className={field}>Start<input disabled={readOnly} required className={input} type="time" name="start" /></label>
      <label className={field}>End<input disabled={readOnly} required className={input} type="time" name="end" /></label>
      <label className={field + ' sm:col-span-2 lg:col-span-3'}>Reason<input disabled={readOnly} required className={input} name="reason" maxLength={255} /></label>
      <button disabled={readOnly || busy} className={button + ' self-end'}>Request correction</button>
    </form>}
    <p role="status" className="text-sm">{message}</p>
    <div className="mt-3 max-h-72 overflow-auto">
      {!rows.length && <p className="text-sm text-[#735c49]">No correction requests.</p>}
      {rows.map(row => <article key={row.id} className="border-t border-[#e8dcd1] py-3 text-sm">
        <strong>{row.employeeId} / {row.afterIn.slice(0,10)} / Site {row.siteId}</strong> &middot; {row.status}
        <p>{shift(row.beforeIn, row.beforeOut)} &rarr; {shift(row.afterIn, row.afterOut)}</p>
        <p>{row.reason}</p>
        <p className="text-xs text-[#735c49]">Requested by #{row.requesterId} on {new Date(row.requestedAt).toLocaleString()}
          {row.decidedAt && ' / Reviewed by #' + row.deciderId + ' on ' + new Date(row.decidedAt).toLocaleString()}</p>
        {review && row.status === 'PENDING' && <div className="mt-2 flex gap-3">
          <button disabled={readOnly || busy} className={button} onClick={() => send('/' + row.id + '/approve')}>Approve</button>
          <button disabled={readOnly || busy} className="px-3 text-[#9a0002]" onClick={() => send('/' + row.id + '/reject')}>Reject</button>
        </div>}
      </article>)}
    </div>
  </section>;
}
