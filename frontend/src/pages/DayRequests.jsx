import React, { useEffect, useState } from 'react';
import api from '../services/api';
import OvertimePanel from './OvertimePanel';

const field = 'flex flex-col gap-1 text-xs font-semibold';
const box = 'min-w-0 rounded-lg border border-[#d8c6b7] bg-white px-3 py-2 text-sm font-normal';
const action = 'rounded-lg bg-[#9a0002] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50';
const time = t => t?.slice(0, 5);

export default function DayRequests({ employee }) {
  const [routine, setRoutine] = useState({});
  const [missing, setMissing] = useState([]);
  const [rows, setRows] = useState([]);
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const prefix = employee ? '/employee' : '/admin';
  const [reload, setReload] = useState(0);
  useEffect(() => {
    let active = true;
    const read = (path, set, list = true) => api.get(path).then(r => {
      if (active) set(list ? Array.isArray(r.data) ? r.data : [] : r.data || {});
    }).catch(err => { if (active) setMessage(err.message); });
    read(prefix + '/outings', setRows);
    read(employee ? '/employee/attendance/missing-returns' : '/admin/missing-returns', setMissing);
    if (employee) read('/employee/attendance/routine', setRoutine, false);
    return () => { active = false; };
  }, [employee, prefix, reload]);

  async function submit(e, id) {
    e.preventDefault();
    const form = e.currentTarget;
    const body = Object.fromEntries(new FormData(form));
    setBusy(true);
    try {
      await api.post(prefix + '/outings' + (id ? '/' + id + '/decision' : ''), body);
      form.reset();
      setMessage(id ? 'Decision saved.' : 'Sent to HR for approval.');
      setReload(n => n + 1);
    } catch (error) { setMessage(error.message); }
    finally { setBusy(false); }
  }

  return <>
    {employee && routine.name && <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl bg-[#3d2b1f] p-4 text-white">
      <div><strong>{routine.name}</strong><p className="text-sm">{routine.day} · {routine.lateGrace} min grace · OT {routine.rate}×</p></div>
      <strong className="tabular-nums">{time(routine.start)} – {time(routine.end)}
        {routine.lunchStart && <span className="ml-3 text-sm">Lunch {time(routine.lunchStart)} – {time(routine.lunchEnd)}</span>}
      </strong>
    </div>}
    {missing.length > 0 && <section className="rounded-xl border border-amber-300 bg-amber-50 p-4 text-sm" role="status">
      <strong>Missing check-in after lunch</strong>
      {missing.map(row => <p key={row.id || row.employeeId + row.workday}>
        {employee ? row.date + ' · Check in now if returning, or use Report incorrect or missing punch above.' :
          row.employeeId + ' · Expected ' + row.expected?.replace('T', ' ').slice(0, 16)}
      </p>)}
    </section>}
    <section className="rounded-2xl bg-[#fffbf7] p-5 text-[#3d2b1f] shadow-sm">
      <div className="flex items-center justify-between">
        <h3 className="text-lg font-bold">{employee ? 'Request time outside' : 'Outing requests'}</h3>
        <button type="button" className="text-sm font-semibold text-[#9a0002]" onClick={() => { setMessage(''); setReload(n => n + 1); }}>Refresh outings</button>
      </div>
      <p className="text-xs">An approved outing needs no departure or return punch. Keep scheduled lunch and final checkout punches.</p>
      {employee && <form onSubmit={e => submit(e)} className="my-4 grid items-end gap-3 sm:grid-cols-2 lg:grid-cols-5">
        <label className={field}>Workday<input type="date" className={box} name="workday" required /></label>
        <label className={field}>Leave at<input type="time" className={box} name="departure" required /></label>
        <label className={field}>Return by<input type="time" className={box} name="arrival" required /></label>
        <label className={field}>Reason<input className={box} name="reason" required maxLength="255" /></label>
        <button className={action} disabled={busy}>Send request</button>
      </form>}
      {message && <p role="status" className="py-2 text-sm">{message}</p>}
      {!rows.length && <p className="mt-3 text-sm">No outing requests.</p>}
      {rows.map(row => <article key={row.id} className="mt-3 flex flex-wrap items-center justify-between gap-2 border-t border-[#e8dcd1] pt-3 text-sm">
        <div className="min-w-0 break-words">
          <strong>{!employee && row.employeeId + ' · '}{row.workday} · {time(row.departure)} – {time(row.arrival)}</strong>
          <p>{row.reason}</p>{row.note && <p>HR feedback · {row.note}</p>}
        </div>
        {!employee && row.status === 'PENDING' ? <form className="flex flex-wrap items-end gap-2" onSubmit={e => submit(e, row.id)}>
          <label className={field}>Decision<select className={box} required name="status" defaultValue="">
            <option disabled value="">Choose…</option>
            <option value="PAID">Approve paid</option><option value="UNPAID">Approve unpaid</option><option value="REJECTED">Reject</option>
          </select></label>
          <label className={field}>Employee-visible note<input name="note" className={box} required maxLength="255" /></label>
          <button disabled={busy} className={action}>Save decision</button>
        </form> : <strong>{row.status}</strong>}
      </article>)}
    </section>
    <OvertimePanel employee={employee} automatic={!!routine.name} />
  </>;
}
