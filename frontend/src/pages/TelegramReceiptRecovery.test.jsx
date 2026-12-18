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
  } finally {
    await act(async () => { root.unmount(); });
    host.remove();
    delete window.Telegram;
    delete global.IS_REACT_ACT_ENVIRONMENT;
  }
});
