import React, { useCallback, useEffect, useState } from 'react';
import api from '../services/api';

const field = 'flex flex-col gap-1 text-xs font-semibold text-[#63483a]';
const input = 'rounded-lg border border-[#d8c6b7] bg-white px-3 py-2 text-sm font-normal';
const button = 'rounded-lg bg-[#9a0002] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50';

export default function WorkSchedulePanel({ readOnly = false }) {
  const [schedules, setSchedules] = useState([]);
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      const { data } = await api.get('/admin/schedules');
      setSchedules(data || []);
    } catch (err) {
      setMessage(err.message || 'Unable to load schedules');
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  async function handleCreate(e) {
    e.preventDefault();
    if (readOnly) return;
    setBusy(true);
    setMessage('');
    const form = e.currentTarget;
    const raw = Object.fromEntries(new FormData(form));
    try {
      await api.post('/admin/schedules', {
        employeeId: raw.employeeId.trim(),
        startDate: raw.startDate,
        startTime: raw.startTime,
        endDate: raw.endDate,
        endTime: raw.endTime,
        graceMinutes: Number(raw.graceMinutes || 30),
        cutoffInclusive: raw.boundary === "inclusive",
      });
      form.reset();
      setMessage('Shift schedule saved in worksite local time.');
      await load();
    } catch (err) {
      setMessage(err.data?.error || err.message || 'Could not save schedule');
    } finally {
      setBusy(false);
    }
  }

  async function handleDelete(id) {
    if (readOnly) return;
    setBusy(true);
    try {
      await api.delete(`/admin/schedules/${id}`);
      setMessage('Schedule removed.');
      await load();
    } catch (err) {
      setMessage(err.data?.error || err.message || 'Could not remove schedule');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="mb-6 rounded-2xl bg-[#fffbf7] p-5 text-[#3d2b1f] shadow-sm">
      <div className="flex items-center justify-between gap-3">
        <div>
          <h3 className="text-lg font-bold">Check-in and checkout times</h3>
          <p className="text-xs text-[#735c49]">Enter explicit start and end dates in the worksite time zone.</p>
        </div>
        <button type="button" onClick={load} className="text-sm font-semibold text-[#9a0002]">Refresh</button>
      </div>

      {!readOnly && (
        <form onSubmit={handleCreate} className="my-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-6">
          <label className={field}>Employee ID<input required name="employeeId" className={input} placeholder="000001" /></label>
          <label className={field}>Start date<input required type="date" name="startDate" className={input} /></label>
          <label className={field}>Check-in time<input required type="time" name="startTime" className={input} /></label>
          <label className={field}>End date<input required type="date" name="endDate" className={input} /></label>
          <label className={field}>Checkout time<input required type="time" name="endTime" className={input} /></label>
          <label className={field}>Grace (min)<input type="number" min="0" max="240" defaultValue="30" name="graceMinutes" className={input} /></label>
          <label className={field + ' sm:col-span-2 lg:col-span-3'}>When does checkout become overdue?
            <select name="boundary" required defaultValue="" className={input}>
              <option value="" disabled>Choose the grace deadline rule</option>
              <option value="inclusive">At the deadline (06:30:00 for 06:00 + 30 min)</option>
              <option value="strict">Only after the deadline (later than 06:30:00)</option>
            </select>
          </label>
          <div className="sm:col-span-2 lg:col-span-3 self-end">
            <button disabled={busy} className={button} type="submit">{busy ? 'Saving…' : 'Assign shift schedule'}</button>
          </div>
        </form>
      )}

      {message && <p role="status" className="mb-2 text-sm text-[#63483a]">{message}</p>}

      <div className="max-h-64 overflow-auto">
        {!schedules.length ? (
          <p className="text-sm text-[#735c49]">No active shift schedules for this worksite.</p>
        ) : (
          schedules.map(s => (
            <div key={s.id} className="flex flex-wrap items-center justify-between gap-2 border-t border-[#e8dcd1] py-2.5 text-sm">
              <div>
                <strong>{s.employeeName} ({s.employeeId})</strong> · {s.startDate} {String(s.startTime).slice(0, 5)} &rarr; {s.endDate} {String(s.endTime).slice(0, 5)}
                {s.overnight && <span className="ml-2 rounded-full bg-[#e0f2fe] px-2 py-0.5 text-xs font-semibold text-[#0369a1]">Overnight</span>}
                <p className="text-xs text-[#735c49]">{s.worksiteName} ({s.timezone}) · Grace {s.graceMinutes} min · Overdue {s.cutoffInclusive ? "at" : "after"} the deadline</p>
              </div>
              {!readOnly && (
                <button type="button" disabled={busy} onClick={() => handleDelete(s.id)}
                  className="text-xs font-semibold text-[#9a0002] underline disabled:opacity-50">
                  Remove
                </button>
              )}
            </div>
          ))
        )}
      </div>
    </section>
  );
}
