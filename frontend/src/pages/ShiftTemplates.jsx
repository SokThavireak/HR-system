import React, { useEffect, useState } from 'react';
import api from '../services/api';

const field = 'flex min-w-0 flex-col gap-1 text-xs font-semibold';
const input = 'w-full min-w-0 rounded-lg border border-[#d8c6b7] bg-white px-3 py-2 text-sm font-normal';
const days = ['Mon','Tue','Wed','Thu','Fri','Sat','Sun'];
const url = '/admin/shift-templates';
const hm = time => time?.slice(0, 5);

function Timeline({ shift }) {
  return <div className="flex flex-wrap items-center gap-2 py-2 text-sm tabular-nums">
    <strong>{hm(shift.startTime)}</strong><span className="h-1 min-w-6 flex-1 rounded bg-[#9a0002]" />
    {shift.lunchStart && <>
      <span className="rounded-md border border-dashed border-[#aa917f] px-2 py-1">Lunch {hm(shift.lunchStart)} – {hm(shift.lunchEnd)}</span>
      <span className="h-1 min-w-6 flex-1 rounded bg-[#9a0002]" />
    </>}
    <strong>{hm(shift.endTime)} {shift.endTime < shift.startTime && '(next day)'}</strong>
  </div>;
}

export function SchedulePicker({ form, setForm }) {
  const [items, setItems] = useState([]);
  const [error, setError] = useState('');
  useEffect(() => {
    api.get(url).then(r => setItems(Array.isArray(r.data) ? r.data : []))
      .catch(() => setError('Could not load work schedules.'));
  }, []);
  const selected = items.find(t => t.id === form.shiftTemplateId);
  return <div className="rounded-xl border border-[#e8dcd1] bg-[#fffbf7] p-4">
    <div className="grid gap-3 sm:grid-cols-3">
      <label className={field}>Recurring schedule
        <select className={input} required={!!items.length} value={form.shiftTemplateId || ''} onChange={e => {
          const t = items.find(i => i.id === Number(e.target.value));
          setForm({ ...form, shiftTemplateId: t?.id, workStartTime: hm(t?.startTime) || '', workEndTime: hm(t?.endTime) || '' });
        }}>
          <option value="">Choose a template</option>
          {items.map(t => <option key={t.id} value={t.id}>{t.name} · #{t.id}</option>)}
        </select>
      </label>
      <label className={field}>Check-in<input type="time" className={input} required={!!selected} value={form.workStartTime || ''}
        onChange={e => setForm({ ...form, workStartTime: e.target.value })} /></label>
      <label className={field}>Checkout<input type="time" className={input} disabled={!selected} required={!!selected}
        value={form.workEndTime || ''} onChange={e => setForm({ ...form, workEndTime: e.target.value })} /></label>
    </div>
    {selected ? <><Timeline shift={{ ...selected, startTime: form.workStartTime, endTime: form.workEndTime }} />
      <p className="text-xs">Time changes here apply only to this employee. Late grace is {selected.lateGrace} min.</p></> :
      <p className="mt-2 text-xs">{error || 'Create templates under Attendance. Choose one to set individual hours.'}</p>}
  </div>;
}

export default function ShiftTemplates() {
  const [items, setItems] = useState([]);
  const [split, setSplit] = useState(false);
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    api.get(url).then(r => setItems(Array.isArray(r.data) ? r.data : []))
      .catch(e => setMessage(e.message));
  }, []);
  async function save(e) {
    e.preventDefault();
    const form = e.currentTarget;
    const data = new FormData(form);
    const body = Object.fromEntries(data);
    body.weekdays = data.getAll('weekdays').join('');
    body.cutoffInclusive = body.cutoffInclusive === 'true';
    if (!body.weekdays) return setMessage('Select at least one working day.');
    setBusy(true);
    try {
      const response = await api.post(url, body);
      setItems(prev => [response.data, ...prev]);
      setSplit(false);
      form.reset();
      setMessage('Saved. Assign this template in User Management.');
    } catch (err) { setMessage(err.message); }
    finally { setBusy(false); }
  }
  return <section className="rounded-2xl bg-[#fffbf7] p-5 text-[#3d2b1f] shadow-sm">
    <h3 className="text-lg font-bold">Recurring shifts</h3>
    <p className="text-xs">Save a workweek for your site. Assign it when adding or editing staff.</p>
    <div className="mt-3 grid gap-3 md:grid-cols-2">
      {items.map(t => <div key={t.id} className="rounded-xl border border-[#e8dcd1] bg-white px-4 py-3">
        <strong>{t.name} · #{t.id}</strong>
        <Timeline shift={t} />
        <p className="text-xs">{days.filter((_, i) => t.weekdays.includes(String(i + 1))).join(' · ')} · {t.lateGrace} min grace</p>
        <p className="mt-1 text-xs">Checkout overdue {t.cutoffInclusive ? 'at' : 'after'} end + {t.checkoutGrace} min</p>
        <p className="mt-1 text-xs">OT · Regular {t.regularRate}× · Weekend {t.weekendRate}× · Holiday {t.holidayRate}×</p>
        {t.holidays && <p className="mt-1 break-words text-xs">Holidays · {t.holidays}</p>}
      </div>)}
    </div>
    <details className="mt-3" open={!items.length}>
      <summary className="cursor-pointer font-semibold text-[#9a0002]">New schedule template</summary>
      <form onSubmit={save} className="mt-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        <label className={field}>Template name<input className={input} name="name" required maxLength={80} placeholder="Office team" /></label>
        <label className={field}>Check-in<input type="time" name="startTime" className={input} required defaultValue="08:00" /></label>
        <label className={field}>Checkout<input type="time" name="endTime" className={input} required defaultValue="17:00" /></label>
        <label className={field}>Late grace (minutes)<input type="number" name="lateGrace" className={input} min="0" max="240" required defaultValue="15" /></label>
        <label className={field}>Checkout grace (minutes)<input type="number" name="checkoutGrace" className={input} min="0" max="240" required defaultValue="30" /></label>
        <label className={field}>Overdue checkout<select name="cutoffInclusive" className={input} defaultValue="false">
          <option value="false">After the deadline</option>
          <option value="true">At the deadline</option>
        </select></label>
        <label className="col-span-full text-sm font-semibold"><input type="checkbox" checked={split} onChange={e => setSplit(e.target.checked)} /> Require lunch checkout and return</label>
        {split && <>
          <label className={field}>Start lunch<input type="time" name="lunchStart" className={input} required defaultValue="12:00" /></label>
          <label className={field}>Return from lunch<input type="time" name="lunchEnd" className={input} required defaultValue="13:00" /></label>
        </>}
        <fieldset className="col-span-full flex flex-wrap gap-2">
          <legend className="mb-2 text-xs font-semibold">Working days · unchecked days are days off</legend>
          {days.map((day, i) => <label className="rounded-lg border border-[#d8c6b7] bg-white p-2 text-sm" key={day}>
            <input type="checkbox" name="weekdays" value={i + 1} defaultChecked={i < 5} /> {day}</label>)}
        </fieldset>
        <label className={field + ' col-span-full'}>Public holidays (comma-separated dates)
          <input className={input} name="holidays" placeholder="2027-01-01, 2027-04-14" />
        </label>
        {[['regularRate','Normal day'], ['weekendRate','Weekend / day off'], ['holidayRate','Public holiday']].map(([name, title]) =>
          <label key={name} className={field}>{title} OT multiplier<input className={input} type="number" name={name}
            min="0.01" max="100" step="0.01" required defaultValue="1.50" /></label>)}
        <button type="submit" disabled={busy} className="self-end rounded-lg bg-[#9a0002] px-4 py-2 text-sm font-semibold text-white">Save template</button>
      </form>
    </details>
    {message && <p role="status" className="mt-2 text-sm">{message}</p>}
  </section>;
}
