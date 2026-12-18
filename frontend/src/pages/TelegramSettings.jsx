import React, { useEffect, useState } from 'react';
import { employeeService } from '../services/employeeService';

export default function TelegramSettings() {
  const [linked, setLinked] = useState(null);
  const [remindersEnabled, setRemindersEnabled] = useState(true);
  const [link, setLink] = useState('');
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);

  async function refresh() {
    try {
      const { data } = await employeeService.getTelegramStatus();
      setLinked(data.linked);
      if (typeof data.remindersEnabled === 'boolean') setRemindersEnabled(data.remindersEnabled);
      if (data.linked) setLink('');
      setMessage('');
    } catch (error) { setMessage(error.message); }
  }
  useEffect(() => { refresh(); }, []);

  async function update() {
    setBusy(true);
    try {
      if (linked || link) {
        await employeeService.unlinkTelegram();
        setLink('');
        await refresh();
      } else {
        setLink((await employeeService.createTelegramLinkToken()).data.deepLink);
        setMessage('');
      }
    } catch (error) { setMessage(error.message); }
    finally { setBusy(false); }
  }

  async function toggleReminders(e) {
    const next = e.target.checked;
    setBusy(true);
    try {
      await employeeService.updateTelegramPreferences(next);
      setRemindersEnabled(next);
      setMessage(next ? 'Missed-checkout Telegram reminders enabled.' : 'Missed-checkout Telegram reminders paused.');
    } catch (error) { setMessage(error.message); }
    finally { setBusy(false); }
  }

  return <section className="mb-5 rounded-2xl bg-[#fffbf7] p-5 shadow-sm">
    <h3 className="font-bold">Telegram attendance</h3>
    <p className="my-2 text-sm" role="status">{message || (linked ? 'Linked. Use the bot menu for attendance.' :
      link ? 'Open the private bot, tap Start, then refresh here. Keep the single-use link private.' :
      'Connect your own Telegram account to use mobile attendance.')}</p>
    <div className="flex flex-wrap items-center gap-4 text-sm font-semibold text-[#9a0002]">
      {link && <a href={link} target="_blank" rel="noreferrer">Open Telegram</a>}
      <button disabled={busy || linked === null} onClick={update}>{linked ? 'Unlink Telegram' : link ? 'Cancel link' : 'Create one-time link'}</button>
      <button onClick={refresh}>Refresh status</button>
    </div>
    {linked && (
      <label className="mt-3 flex items-center gap-2 text-xs text-[#63483a]">
        <input type="checkbox" checked={remindersEnabled} disabled={busy} onChange={toggleReminders} />
        Send private Telegram reminder if a scheduled shift misses checkout
      </label>
    )}
  </section>;
}
