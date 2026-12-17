import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import TelegramMiniAppPage from './TelegramMiniAppPage';
import api from '../services/api';

jest.mock('../services/api', () => ({ post: jest.fn(), get: jest.fn() }));

test('retry a failed session, sign in and open attendance without reusing a successful proof', async () => {
  global.IS_REACT_ACT_ENVIRONMENT = true;
  window.Telegram = { WebApp: { initData: 'signed-proof', ready: jest.fn() } };
  const host = document.createElement('div');
  document.body.appendChild(host);
  const root = createRoot(host);
  try {
    api.post.mockRejectedValueOnce({ status: 500, message: 'Internal server error' })
      .mockResolvedValueOnce({ data: { loginRequired: true, account: '@employee' } })
      .mockRejectedValueOnce({ data: { error: 'Invalid credentials' } })
      .mockResolvedValueOnce({ data: { session: 'attendance-session' } });
    api.get.mockResolvedValueOnce({ data: { employee: { firstName: 'Test' }, worksiteAssigned: true } });
    await act(async () => { root.render(<TelegramMiniAppPage />); });
    expect(host.textContent).not.toContain('Check In');
    expect(host.textContent).not.toContain('Retry Location');
    expect(host.querySelector('button').textContent).toBe('Retry sign-in');
    await act(async () => { host.querySelector('button').click(); });
    expect(host.textContent).toContain('@employee');
    const username = host.querySelector('[name=username]');
    const password = host.querySelector('[name=password]');
    expect(password.type).toBe('password');
    username.value = ' 012345 ';
    const submit = () => host.querySelector('form').dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    password.value = 'incorrect';
    await act(async () => { submit(); });
    expect(host.querySelector('[role=alert]').textContent).toBe('Invalid credentials');
    expect(password.value).toBe('');
    password.value = ' pasted test value ';
    await act(async () => { submit(); });
    expect(api.post).toHaveBeenCalledTimes(4);
    expect(api.post).toHaveBeenLastCalledWith('/telegram/mini-app/login',
      { username: '012345', password: ' pasted test value ' },
      { headers: { 'X-Telegram-Init-Data': 'signed-proof' } });
    expect(api.get).toHaveBeenCalledWith('/telegram/mini-app/status',
      { headers: { 'X-Telegram-Session': 'attendance-session' } });
    expect(host.textContent).toContain('Check In');
    expect(host.querySelector('form')).toBeNull();
    expect(localStorage.length).toBe(0);
  } finally {
    await act(async () => { root.unmount(); });
    host.remove();
    delete window.Telegram;
    delete global.IS_REACT_ACT_ENVIRONMENT;
  }
});
