import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import TelegramMiniAppPage from './TelegramMiniAppPage';
import api from '../services/api';

jest.mock('../services/api', () => ({ post: jest.fn(), get: jest.fn() }));

test('linked employee views attendance receipt after midnight and checks status read-only', async () => {
  global.IS_REACT_ACT_ENVIRONMENT = true;
  window.Telegram = { WebApp: { initData: 'signed-linked-proof', ready: jest.fn(), close: jest.fn() } };
  const host = document.createElement('div');
  document.body.appendChild(host);
  const root = createRoot(host);
  try {
    api.post.mockResolvedValueOnce({
      data: {
        linked: true,
        statusToken: 'read-only-status-token',
        receipt: {
          state: 'CHECKED_IN',
          latestAction: 'CLOCK_IN',
          workday: '2026-12-18',
          recordedAt: '2026-12-18T22:00:00',
          worksite: 'North Plant',
          worksiteTimezone: 'Asia/Phnom_Penh',
          openShift: true,
          overdue: false,
        },
      },
    });
    api.get.mockResolvedValueOnce({
      data: {
        state: 'CHECKED_OUT',
        latestAction: 'CLOCK_OUT',
        workday: '2026-12-18',
        recordedAt: '2026-12-19T06:00:00',
        worksite: 'North Plant',
        worksiteTimezone: 'Asia/Phnom_Penh',
        openShift: false,
        overdue: false,
      },
    });

    await act(async () => { root.render(<TelegramMiniAppPage />); });

    expect(host.textContent).toContain('Attendance receipt');
    expect(host.textContent).toContain('Checked in (open shift)');
    expect(host.textContent).toContain('North Plant');
    expect(host.textContent).toContain('2026-12-18');
    expect(window.Telegram.WebApp.close).not.toHaveBeenCalled();

    const checkBtn = [...host.querySelectorAll('button')].find(b => b.textContent.includes('Check status'));
    expect(checkBtn).toBeTruthy();

    await act(async () => { checkBtn.click(); });

    expect(api.get).toHaveBeenCalledWith('/telegram/mini-app/status', {
      headers: { 'X-Telegram-Status-Token': 'read-only-status-token' },
    });
    expect(api.post).toHaveBeenCalledTimes(1); // Never re-sent punch or session
    expect(host.textContent).toContain('Checked out');
    expect(host.textContent).toContain('2026-12-19 06:00');

    // Open History tab and Corrections tab inside Mini App, retry after lost response using same idempotencyKey
    api.get.mockResolvedValueOnce({
      data: [{
        id: 55,
        date: '2026-12-18',
        clockInTime: '2026-12-18T22:00:00',
        clockOutTime: '2026-12-19T06:00:00',
        checkInWorksiteName: 'North Plant',
        status: 'PRESENT',
      }],
    });
    const historyTab = [...host.querySelectorAll('button')].find(b => b.textContent === 'History');
    await act(async () => { historyTab.click(); });
    expect(api.get).toHaveBeenLastCalledWith('/telegram/mini-app/history', {
      headers: { 'X-Telegram-Status-Token': 'read-only-status-token' },
    });
    expect(host.textContent).toContain('My attendance history');

    api.get.mockResolvedValueOnce({ data: [] });
    const reportBtn = [...host.querySelectorAll('button')].find(b => b.textContent === 'Report issue');
    await act(async () => { reportBtn.click(); });
    expect(host.textContent).toContain('Correct shift (2026-12-18)');

    host.querySelector('[name=start]').value = '22:00';
    host.querySelector('[name=end]').value = '06:00';
    host.querySelector('[name=endDate]').value = '2026-12-19';
    host.querySelector('[name=reason]').value = 'Late checkout tap';

    // Simulate lost response then retry -> exact same idempotencyKey reused
    api.post.mockRejectedValueOnce({ message: 'Network Error' })
      .mockResolvedValueOnce({ data: { id: 91, workday: '2026-12-18', status: 'SUBMITTED_TO_HR', stageLabel: 'Submitted to site HR', reason: 'Late checkout tap' } });
    api.get.mockResolvedValueOnce({
      data: [{ id: 91, workday: '2026-12-18', status: 'SUBMITTED_TO_HR', stageLabel: 'Submitted to site HR', reason: 'Late checkout tap' }],
    });

    const submitForm = () => host.querySelector('form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    await act(async () => { submitForm(); });
    const firstKey = api.post.mock.calls[1][1].idempotencyKey;
    expect(firstKey).toBeTruthy();
    await act(async () => { submitForm(); });
    const retryKey = api.post.mock.calls[2][1].idempotencyKey;
    expect(retryKey).toBe(firstKey);
    expect(host.textContent).toContain('Submitted to site HR');
  } finally {
    await act(async () => { root.unmount(); });
    host.remove();
    delete window.Telegram;
    delete global.IS_REACT_ACT_ENVIRONMENT;
  }
});
