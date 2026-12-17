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
jest.mock('../pages/EmployeeDashboard', () => ({ demo }) => demo ? 'Employee sandbox' : 'Real employee');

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

test.each([
  ['Super Admin Viewer', 'super.viewer@demo.example', 'ViewSuper!26', 'Super Admin Viewer'],
  ['HR Admin Viewer', 'hr.viewer@demo.example', 'ViewHR!26', 'HR Admin Viewer'],
  ['Employee', 'employee@demo.example', 'TryStaff!26', 'Employee sandbox'],
])('public %s login fills both fields and never sends credentials to the API', async (label, email, password, text) => {
  await act(async () => { root.render(<App />); });
  expect(host.textContent).toContain(email);
  expect(host.textContent).toContain(password);
  const fill = () => host.querySelector('[aria-label="Fill ' + label + ' login"]').click();
  await act(async () => { fill(); });
  const field = host.querySelector('#password');
  expect(host.querySelector('#email').value).toBe(email);
  expect(field.value).toBe(password);
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(field, 'wrong');
    field.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await click('Sign in');
  expect(host.textContent).toContain('Check the demo password');
  await act(async () => { fill(); });
  await click('Sign in');
  expect(host.textContent).toContain(text);
  expect(authService.login).not.toHaveBeenCalled();
  expect(localStorage.length).toBe(0);
});

test('only two client previews, no real accounts, API authentication or edit actions', async () => {
  await act(async () => { root.render(<App />); });
  expect(button('Employee')).toBeUndefined();
  expect(button('Sign in')).toBeDefined();
  expect(button('Super Admin')).toBeUndefined();
  expect(button('HR Admin')).toBeUndefined();
  await act(async () => { host.querySelector('[aria-label="Fill Super Admin Viewer login"]').click(); });
  await click('Sign in');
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
  expect(host.querySelector('select')).toBeNull();
  await click('Payroll');
  expect(host.querySelector('h1').textContent).toBe('Payroll');
  await click('Back to sign in');
  await act(async () => { host.querySelector('[aria-label="Fill HR Admin Viewer login"]').click(); });
  await click('Sign in');
  expect(button('Worksites')).toBeUndefined();
  expect(button('HR accounts')).toBeUndefined();
  expect(host.querySelector('select')).toBeNull();
  expect(host.textContent).toContain('Recent activity');
  for (const section of ['Employees', 'Departments', 'Attendance', 'Leave requests', 'Payroll', 'Performance']) {
    await click(section);
    expect(host.querySelector('h1').textContent).toBe(section);
    expect(host.querySelector('tbody tr')).not.toBeNull();
    expect(host.querySelector('form, input:not([type=search])')).toBeNull();
    expect(host.textContent).not.toMatch(/Real admin|Real employee|Real super admin|Create|Delete|Edit|Reject request/);
  }
  expect(host.textContent).toContain('Read-only sample data');
  expect(localStorage.length).toBe(0);
  expect(authService.login).not.toHaveBeenCalled();
  expect(authService.getCurrentUser).not.toHaveBeenCalled();
});

test.each([['ROLE_SUPER_ADMIN_VIEWER', 'Super Admin Viewer'], ['ROLE_HR_VIEWER', 'HR Admin Viewer'], ['ROLE_EMPLOYEE', 'Real employee'],
  ['ROLE_SUPER_ADMIN', 'Real super admin'], ['ROLE_HR_ADMIN', 'Real admin']])('signed-in route for %s', async (role, label) => {
  localStorage.setItem('hrms_token', 'test');
  authService.getCurrentUser.mockResolvedValueOnce({ data: { id: 1, roles: [role] } });
  await act(async () => { root.render(<App />); });
  expect(host.textContent).toContain(label);
  if (role.endsWith('_VIEWER')) {
    expect(host.querySelector('select')).toBeNull();
    await click('Sign out');
    expect(localStorage.getItem('hrms_token')).toBeNull();
    expect(button('Sign in')).toBeDefined();
  }
});
