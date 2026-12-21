import React, { useCallback, useEffect, useState } from 'react';
import api from '../services/api';

const field = 'min-w-0 rounded-lg border border-[#d8c6b7] bg-white px-3 py-2 text-sm font-normal';
const label = 'flex flex-col gap-1 text-xs font-semibold';
const action = 'rounded-lg bg-[#9a0002] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50';

function duration(minutes) {
  return [Math.floor(minutes / 60) ? Math.floor(minutes / 60) + 'h' : '', minutes % 60 ? minutes % 60 + 'm' : ''].filter(Boolean).join(' ');
}

export default function OvertimePanel({ employee, automatic = false }) {
  const path = employee ? '/employee/overtime' : '/admin/overtime';
  const [rows, setRows] = useState([]);
  const [message, setMessage] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [history, setHistory] = useState(false);
  const load = useCallback(async () => {
    setLoading(true);
    try {
      const { data } = await api.get(path);
      setRows(data);
    } catch (err) {
      setRows([]);
      setMessage(err.message || 'Unable to load overtime requests.');
    } finally {
      setLoading(false);
    }
  }, [path]);
  useEffect(() => { load(); }, [load]);

  async function save(event, id) {
    event.preventDefault();
    if (busy) return;
    const form = event.currentTarget;
    const raw = Object.fromEntries(new FormData(form));
    const status = raw.status;
    if (id && !status) return;
    setBusy(true);
    setMessage('');
    try {
      if (id) {
        await api.post(path + '/' + id + '/decision', { status, note: raw.note.trim(), version: rows.find(r => r.id === id)?.version });
      } else {
        await api.post(path, { workday: raw.workday, minutes: Number(raw.minutes), reason: raw.reason.trim() });
      }
      form.reset();
      setMessage(id ? 'Decision saved and visible to the employee.' : 'Request sent to site HR.');
      await load();
    } catch (err) {
      setMessage(err.status === 409 ? (id ? 'Already reviewed. Refresh to see the decision.' :
        'A request already exists for this workday.') : err.message || 'Could not save the request.');
    } finally {
      setBusy(false);
    }
  }

  const pending = rows.filter(row => row.status === 'PENDING');
  const visible = employee ? rows : history ? rows.filter(row => row.status !== 'PENDING') : pending;
  return (
    <section className="mb-6 rounded-2xl bg-[#fffbf7] p-5 text-[#3d2b1f] shadow-sm" aria-label="Overtime requests">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="text-lg font-bold">{employee ? automatic ? 'My overtime' : 'Request overtime' : 'Overtime requests'}</h3>
        <button type="button" className="text-sm font-semibold text-[#9a0002]" disabled={loading || busy}
          onClick={() => { setMessage(''); load(); }}>Refresh requests</button>
      </div>
      <p className="text-xs text-[#735c49]">Extra work after scheduled checkout goes to HR automatically. Approved overtime is included when generating payroll.</p>
      {employee ? !automatic && (
        <form onSubmit={e => save(e)} className="my-4 grid items-end gap-3 sm:grid-cols-2 lg:grid-cols-5">
          <label className={label}>Workday<input type="date" name="workday" required className={field} /></label>
          <label className={label}>Extra minutes<input type="number" name="minutes" required min="1" max="1440" placeholder="90" className={field} /></label>
          <label className={label + ' lg:col-span-2'}>Reason<input name="reason" required maxLength="500" className={field} /></label>
          <button type="submit" disabled={busy} className={action}>Request overtime</button>
        </form>
      ) : (
        <div className="mt-4 flex gap-4 text-sm font-semibold">
          {[false, true].map(done => (
            <button key={String(done)} type="button" aria-pressed={history === done} onClick={() => setHistory(done)}
              className={history === done ? 'border-b-2 border-[#9a0002] pb-2 text-[#9a0002]' : 'pb-2'}>
              {done ? 'Reviewed' : 'Pending (' + pending.length + ')'}
            </button>
          ))}
        </div>
      )}
      {message && <p role="status" className="py-2 text-sm">{message}</p>}
      {loading ? <p className="py-3 text-sm">Loading requests…</p> :
        !visible.length && !message && <p className="py-3 text-sm">{employee ? 'No requests yet.' : history ? 'No decisions yet.' : 'No requests waiting for review.'}</p>}
      {!loading && visible.map(row => (
        <article key={row.id} className="flex flex-wrap items-start gap-4 border-t border-[#e8dcd1] py-4 text-sm">
          <div className="min-w-24 border-l-4 border-[#9a0002] pl-3">
            <strong className="block text-xl tabular-nums">{duration(row.minutes)}</strong>
            <time className="text-xs">{row.workday}</time>
          </div>
          <div className="min-w-0 flex-1 break-words">
            {!employee && <strong>{row.name} · {row.employeeId}</strong>}
            <p>{row.reason}</p>
            {row.multiplier && <span className="text-xs">Detected at checkout · {row.multiplier}×</span>}
            {row.decisionNote && <p className="mt-1"><strong>HR feedback</strong> {row.decisionNote}</p>}
          </div>
          {!employee && row.status === 'PENDING' ? (
            <form onSubmit={e => save(e, row.id)} className="flex w-full flex-wrap items-end gap-2 lg:w-auto">
              <label className={label + ' flex-1'}>Employee-visible note<input name="note" required maxLength="500" className={field} /></label>
              <label className={label}>Decision
                <select required name="status" defaultValue="" className={field}>
                  <option disabled value="">Choose…</option>
                  <option value="APPROVED">Approve</option>
                  <option value="REJECTED">Reject</option>
                </select>
              </label>
              <button type="submit" disabled={busy} className={action}>Confirm decision</button>
            </form>
          ) : <strong className="text-xs">{row.status}</strong>}
        </article>
      ))}
    </section>
  );
}
