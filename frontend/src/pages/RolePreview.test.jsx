import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import App from '../App';
import { authService } from '../services/authService';

jest.mock('../services/authService', () => ({ authService: { login: jest.fn(), getCurrentUser: jest.fn() } }));
jest.mock('../components/ui/shader-animation', () => ({ ShaderAnimation: () => null }));
jest.mock('../components/ui/staggered-reveal', () => ({
  StaggerItem: ({ children }) => children, ScrollReveal: ({ children }) => children,
}));
jest.mock('../pages/AdminDashboard', () => () => 'Real admin');
jest.mock('../pages/SuperAdminDashboard', () => () => 'Real super admin');
jest.mock('../pages/EmployeeDashboard', () => () => 'Real employee');

let host, root;
beforeEach(() => {
  global.IS_REACT_ACT_ENVIRONMENT = true;
  localStorage.clear();
  jest.clearAllMocks();
  host = document.createElement('div');
  document.body.appendChild(host);
  root = createRoot(host);
});
afterEach(async () => {
  await act(async () => { root.unmount(); });
  host.remove();
  localStorage.clear();
  delete global.IS_REACT_ACT_ENVIRONMENT;
});

const button = name => [...host.querySelectorAll('button')].find(b => b.textContent.trim() === name);
const click = name => act(async () => { button(name).click(); });

test('only two client previews, no real accounts, API authentication or edit actions', async () => {
  await act(async () => { root.render(<App />); });
  expect(button('Employee')).toBeUndefined();
  expect(button('Sign in')).toBeDefined();
  await click('Super Admin');
  expect(host.textContent).toContain('Riverside Studio');
  await click('Assignments');
  expect(host.querySelectorAll('tbody tr')).toHaveLength(13);
  await click('Employee');
  expect(host.querySelector('th').getAttribute('aria-sort')).toBe('ascending');
  const search = host.querySelector('input[type=search]');
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(search, 'Sophea');
    search.dispatchEvent(new Event('input', { bubbles: true }));
  });
  expect(host.querySelectorAll('tbody tr')).toHaveLength(1);
  const picker = host.querySelector('select');
  expect(picker.options).toHaveLength(2);
  await act(async () => {
    picker.value = 'hr';
    picker.dispatchEvent(new Event('change', { bubbles: true }));
  });
  expect(host.textContent).toContain('Recent activity');
  for (const section of ['Employees', 'Departments', 'Attendance', 'Leave requests', 'Payroll', 'Performance']) {
    await click(section);
    expect(host.querySelector('h1').textContent).toBe(section);
    expect(host.querySelector('tbody tr')).not.toBeNull();
    expect(host.querySelector('form, input:not([type=search])')).toBeNull();
    expect(host.textContent).not.toMatch(/Real admin|Real employee|Real super admin|Create|Delete|Edit|Reject request/);
  }
  await click('Back to sign in');
  await click('HR Admin');
  expect(host.textContent).toContain('Read-only sample data');
  expect(localStorage.length).toBe(0);
  expect(authService.login).not.toHaveBeenCalled();
  expect(authService.getCurrentUser).not.toHaveBeenCalled();
});

test.each([['ROLE_HR_VIEWER', 'Read-only sample data'], ['ROLE_EMPLOYEE', 'Real employee'],
  ['ROLE_SUPER_ADMIN', 'Real super admin'], ['ROLE_HR_ADMIN', 'Real admin']])('signed-in route for %s', async (role, label) => {
  localStorage.setItem('hrms_token', 'test');
  authService.getCurrentUser.mockResolvedValueOnce({ data: { id: 1, roles: [role] } });
  await act(async () => { root.render(<App />); });
  expect(host.textContent).toContain(label);
  if (role === 'ROLE_HR_VIEWER') {
    await click('Sign out');
    expect(localStorage.getItem('hrms_token')).toBeNull();
    expect(button('Sign in')).toBeDefined();
  }
});
