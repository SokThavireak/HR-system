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
  const [twoSessions, setTwoSessions] = useState(false);
  useEffect(() => {
    api.get(url).then(r => setItems(Array.isArray(r.data) ? r.data : []))
      .catch(() => setError('Could not load work schedules.'));
  }, []);
  const selected = items.find(t => t.id === form.shiftTemplateId);
  const showSplit = twoSessions || Boolean(form.lunchStart || form.lunchEnd || selected?.lunchStart);
  const previewShift = {
    ...(selected || {}),
    startTime: form.workStartTime,
    endTime: form.workEndTime,
    lunchStart: showSplit ? (form.lunchStart || selected?.lunchStart || '') : '',
    lunchEnd: showSplit ? (form.lunchEnd || selected?.lunchEnd || '') : '',
  };
  const toggleSecondSession = () => {
    if (showSplit) {
      setTwoSessions(false);
      setForm({ ...form, lunchStart: '', lunchEnd: '' });
    } else {
      setTwoSessions(true);
      setForm({
        ...form,
        lunchStart: form.lunchStart || '12:00',
        lunchEnd: form.lunchEnd || '13:00',
      });
    }
  };
  return <div className="rounded-xl border border-[#e8dcd1] bg-[#fffbf7] p-4">
    <div className="grid gap-3 sm:grid-cols-3">
      <label className={field}>Recurring schedule
        <select className={input} required={!!items.length} value={form.shiftTemplateId || ''} onChange={e => {
          const t = items.find(i => i.id === Number(e.target.value));
          const next = { ...form, shiftTemplateId: t?.id, workStartTime: hm(t?.startTime) || '', workEndTime: hm(t?.endTime) || '' };
          if (t?.lunchStart || t?.lunchEnd) {
            next.lunchStart = hm(t?.lunchStart) || '';
            next.lunchEnd = hm(t?.lunchEnd) || '';
            setTwoSessions(true);
          } else {
            setTwoSessions(false);
          }
          setForm(next);
        }}>
          <option value="">Choose a template</option>
          {items.map(t => <option key={t.id} value={t.id}>{t.name} · #{t.id}</option>)}
        </select>
      </label>
      <label className={field}>{showSplit ? 'Check-in 1' : 'Check-in'}<input type="time" className={input} required={!!selected} value={form.workStartTime || ''}
        onChange={e => setForm({ ...form, workStartTime: e.target.value })} /></label>
      {showSplit ? (
        <label className={field}>Check-out 1<input type="time" className={input} required value={form.lunchStart || ''}
          onChange={e => setForm({ ...form, lunchStart: e.target.value })} /></label>
      ) : (
        <label className={field}>Check-out<input type="time" className={input} required={!!selected}
          value={form.workEndTime || ''} onChange={e => setForm({ ...form, workEndTime: e.target.value })} /></label>
      )}
    </div>
    {showSplit && (
      <div className="mt-3 grid gap-3 sm:grid-cols-3">
        <div className="hidden sm:block" />
        <label className={field}>Check-in 2<input type="time" className={input} required value={form.lunchEnd || ''}
          onChange={e => setForm({ ...form, lunchEnd: e.target.value })} /></label>
        <label className={field}>Check-out 2<input type="time" className={input} required={!!selected || showSplit}
          value={form.workEndTime || ''} onChange={e => setForm({ ...form, workEndTime: e.target.value })} /></label>
      </div>
    )}
    <div className="mt-3 flex flex-wrap items-center justify-between gap-2">
      <button type="button" onClick={toggleSecondSession}
        className="inline-flex items-center gap-1.5 rounded-lg border border-[#d8c6b7] bg-white px-3 py-1.5 text-xs font-semibold text-[#9a0002] hover:bg-[#faf3ec]">
        <span>{showSplit ? '− Remove 2nd check-in / check-out' : '+ Add 2nd check-in / check-out'}</span>
      </button>
      <span className="text-xs text-[#6f5747]">{showSplit ? '2 check-in / check-out pairs per day' : '1 check-in / check-out per day'}</span>
    </div>
    {(previewShift.startTime && previewShift.endTime) ? <><Timeline shift={previewShift} />
      <p className="text-xs">{selected ? `Time changes here apply only to this employee. Late grace is ${selected.lateGrace} min.` : 'Custom hours apply only to this employee.'}</p></> :
      <p className="mt-2 text-xs">{error || 'Pick a template or enter Check-in and Check-out directly. Click + for 2 sessions per day.'}</p>}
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
        <label className={field}>Check-out<input type="time" name="endTime" className={input} required defaultValue="17:00" /></label>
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
