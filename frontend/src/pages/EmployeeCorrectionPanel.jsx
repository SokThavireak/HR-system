import React, { useCallback, useEffect, useRef, useState } from 'react';
import { employeeService } from '../services/employeeService';

const field = 'flex flex-col gap-1 text-xs font-semibold text-[#63483a]';
const input = 'rounded-lg border border-[#d8c6b7] bg-white px-3 py-2 text-sm font-normal';
const button = 'rounded-lg bg-[#9a0002] px-4 py-2 text-sm font-semibold text-white disabled:opacity-50';

function generateIdempotencyKey() {
  return 'emp-corr-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10);
}

export default function EmployeeCorrectionPanel({ demo = false }) {
  const [corrections, setCorrections] = useState([]);
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const idemKeyRef = useRef(generateIdempotencyKey());

  const load = useCallback(async () => {
    if (demo) return;
    try {
      const { data } = await employeeService.getMyCorrections();
      setCorrections(data || []);
    } catch (err) {
      setMessage(err.message || 'Unable to load correction requests');
    }
  }, [demo]);

  useEffect(() => { load(); }, [load]);

  async function handleSubmit(e) {
    e.preventDefault();
    if (demo || busy) return;
    setBusy(true);
    setMessage('');
    const form = e.currentTarget;
    const raw = Object.fromEntries(new FormData(form));
    try {
      await employeeService.submitCorrection({
        workday: raw.workday,
        start: raw.start,
        returnTime: raw.returnTime || null,
        endDate: raw.endDate || raw.workday,
        end: raw.end,
        reason: raw.reason.trim(),
        idempotencyKey: idemKeyRef.current,
      });
      idemKeyRef.current = generateIdempotencyKey();
      form.reset();
      setMessage('Submitted to site HR. Your attendance remains unchanged until approved.');
      await load();
    } catch (err) {
      // Keep the same idempotencyKey on network/uncertain error so retrying resolves to one request
      setMessage(err.data?.error || err.message || 'Unable to confirm submission. Retrying safely reuses this request.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="mb-6 rounded-2xl bg-[#fffbf7] p-5 text-[#3d2b1f] shadow-sm">
      <div className="flex items-center justify-between gap-3">
        <div>
          <h3 className="text-lg font-bold">Report incorrect or missing punch</h3>
          <p className="text-xs text-[#735c49]">Requests go to site HR first, then to Super Admin for final approval.</p>
        </div>
        {!demo && <button type="button" onClick={load} className="text-sm font-semibold text-[#9a0002]">Refresh</button>}
      </div>

      <form onSubmit={handleSubmit} className="my-4 grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
        <label className={field}>Workday<input required type="date" name="workday" disabled={demo} className={input} /></label>
        <label className={field}>Proposed check-in<input required type="time" name="start" disabled={demo} className={input} /></label>
        <label className={field}>Missing lunch return (optional)<input type="time" name="returnTime" disabled={demo} className={input} /></label>
        <label className={field}>End date (overnight)<input type="date" name="endDate" disabled={demo} className={input} /></label>
        <label className={field}>Proposed check-out<input required type="time" name="end" disabled={demo} className={input} /></label>
        <label className={field + ' sm:col-span-2 lg:col-span-4'}>Reason<input required maxLength={255} name="reason" disabled={demo} className={input} placeholder="Explain the incorrect or missing punch" /></label>
        <button disabled={demo || busy} className={button + ' self-end'} type="submit">
          {busy ? 'Submitting…' : 'Submit request'}
        </button>
      </form>

      {message && <p role="status" className="mb-3 text-sm font-medium text-[#63483a]">{message}</p>}

      <div className="max-h-72 overflow-auto">
        {!corrections.length ? (
          <p className="text-sm text-[#735c49]">No correction requests submitted.</p>
        ) : (
          corrections.map(c => (
            <article key={c.id} className="border-t border-[#e8dcd1] py-3 text-sm">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <strong>Workday {c.workday}</strong>
                <span className="rounded-full bg-[#f4e5df] px-2.5 py-0.5 text-xs font-semibold text-[#7a1c1c]">
                  {c.stageLabel || c.status}
                </span>
              </div>
              <p className="mt-1 text-xs text-[#4b382c]">
                {c.returnTime && <span>Lunch return {c.returnTime.slice(11, 16)} · </span>}
                Requested: {c.afterIn?.replace('T', ' ').slice(0, 16)} &rarr; {c.afterOut?.replace('T', ' ').slice(0, 16)}
              </p>
              <p className="text-xs text-[#63483a]">Reason: {c.reason}</p>
              {c.decisionNote && <p className="text-xs font-medium text-[#9a0002]">Decision explanation: {c.decisionNote}</p>}
            </article>
          ))
        )}
      </div>
    </section>
  );
}
