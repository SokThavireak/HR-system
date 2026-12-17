import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import { createEmployeeDemo, exampleEmployee } from './clientDemo';
import EmployeeDashboard from './EmployeeDashboard';
import { captureFreshLocation } from '../services/locationHelper';
import api from '../services/api';

jest.mock('../services/api', () => ({ get: jest.fn(), post: jest.fn(), put: jest.fn(), delete: jest.fn() }));
jest.mock('../services/locationHelper', () => ({ captureFreshLocation: jest.fn() }));
jest.mock('../components/ui/shader-animation', () => ({ ShaderAnimation: () => null }));
jest.mock('../components/ui/staggered-reveal', () => ({
  StaggerItem: ({ children }) => children, ScrollReveal: ({ children }) => children,
}));
jest.mock('../components/ui', () => ({
  ...jest.requireActual('../components/ui'),
  PageTransition: ({ children }) => children,
}));

test('employee demo actions never request GPS, link Telegram or access live services', async () => {
  global.IS_REACT_ACT_ENVIRONMENT = true;
  const original = window.scrollTo;
  window.scrollTo = jest.fn();
  HTMLElement.prototype.scrollTo = jest.fn();
  const host = document.createElement('div');
  document.body.appendChild(host);
  const root = createRoot(host);
  const exit = jest.fn();
  const click = text => act(async () => {
    [...host.querySelectorAll('button')].find(b => b.textContent.trim() === text).click();
  });
  try {
    await act(async () => { root.render(<EmployeeDashboard demo user={exampleEmployee} onLogout={exit}/>); });
    await click('Clock In');
    await click('Clock Out');
    await click('Attendance');
    expect(host.textContent).toContain('My attendance');
    await click('Leaves');
    await click('Reports');
    expect(host.textContent).toContain('1460');
    await click('Profile');
    expect(host.textContent).not.toContain('Link Telegram');
    await click('Exit demo');
    expect(exit).toHaveBeenCalled();
    expect(captureFreshLocation).not.toHaveBeenCalled();
    Object.values(api).forEach(fn => expect(fn).not.toHaveBeenCalled());
  } finally {
    await act(async () => { root.unmount(); });
    host.remove();
    window.scrollTo = original;
    delete HTMLElement.prototype.scrollTo;
    delete global.IS_REACT_ACT_ENVIRONMENT;
  }
});

test('leave requests can be tried and reset for the next client', async () => {
  const demo = createEmployeeDemo();
  await demo.requestLeave({ startDate: '2026-12-23', endDate: '2026-12-24', leaveType: 'IL' });
  const request = (await demo.getMyLeaves()).data[0];
  expect(request.totalDays).toBe(2);
  await demo.cancelLeave(request.id);
  expect((await demo.getMyLeaves()).data[0].status).toBe('CANCELLED');
  expect((await createEmployeeDemo().getMyLeaves()).data).toHaveLength(2);
});
