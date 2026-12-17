import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import App from '../App';
import api from '../services/api';
import { authService } from '../services/authService';

jest.mock('../components/ui/page-transition', () => ({ PageTransition: ({ children }) => children }));
jest.mock('../components/WorksiteMapPicker', () => () => null);
jest.mock('./CorrectionPanel', () => () => 'Correction form');

jest.mock('../services/authService', () => ({ authService: { login: jest.fn(), getCurrentUser: jest.fn() } }));
jest.mock('../components/ui/shader-animation', () => ({ ShaderAnimation: () => null }));
jest.mock('../components/ui/staggered-reveal', () => ({
  StaggeredReveal: ({ children }) => children, StaggerItem: ({ children }) => children, ScrollReveal: ({ children }) => children,
}));
jest.mock('../pages/EmployeeDashboard', () => ({ demo }) => demo ? 'Employee sandbox' : 'Real employee');

let host, root;
beforeEach(() => {
  global.IS_REACT_ACT_ENVIRONMENT = true;
  window.scrollTo = HTMLElement.prototype.scrollTo = jest.fn();
  api.defaults.adapter = jest.fn(async config => ({ config, data: [] }));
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

const expectReadOnly = () => {
  expect(host.textContent).toContain('View only');
  expect(host.querySelector('form, [type="submit"]')).toBeNull();
  const controls = [...host.querySelectorAll('button')].map(b => b.title || b.textContent.trim());
  expect(controls.filter(t => /^(Delete|Edit|Create|Assign|Disable|Enable|Reset Pwd|Approve|Reject|Bulk |Calculate|Mark Paid|Revoke|Submit Review)/.test(t))).toEqual([]);
  expect(host.textContent).not.toContain('Correction form');
  expect(api.defaults.adapter).not.toHaveBeenCalled();
};

test('HR viewer uses every original HR sidebar section and opens review details without live requests', async () => {
  await act(async () => { root.render(<App />); });
  await act(async () => { host.querySelector('[aria-label="Fill HR Admin Viewer login"]').click(); });
  await click('Sign in');
  expect(host.textContent).toContain('Riverside Studio');
  expect(button('Back to Super Admin')).toBeUndefined();
  expectReadOnly();
  for (const [section, sample] of [
    ['User Management', 'Sophea'], ['Department & Position', 'Engineering'],
    ['Attendance', 'Dara'], ['Leave Approvals', 'Sophea'], ['Payroll', 'Sophea'], ['Performance', 'Sophea'],
  ]) {
    await click(section);
    expect(host.querySelector('h1').textContent.trim()).toBe(section);
    expect(host.querySelector('main').textContent).toContain(sample);
    expectReadOnly();
  }
  await act(async () => { host.querySelector('button[title="Details"]').click(); });
  expect(document.body.textContent).toContain('Review Details');
  expect(document.body.textContent).toContain('Clear handovers');
  expectReadOnly();
  await click('Sign Out');
  expect(button('Sign in')).toBeDefined();
  expect(localStorage.length).toBe(0);
  expect(authService.login).not.toHaveBeenCalled();
});

test('Super Admin viewer uses the original console and can open a selected site in the same HR dashboard', async () => {
  await act(async () => { root.render(<App />); });
  await act(async () => { host.querySelector('[aria-label="Fill Super Admin Viewer login"]').click(); });
  await click('Sign in');
  expect(host.textContent).toContain('Super Admin Console');
  expect(host.textContent).toContain('Site assignments');
  expectReadOnly();
  const picker = host.querySelector('[aria-label="HR worksite"]');
  await act(async () => {
    picker.value = '2';
    picker.dispatchEvent(new Event('change', { bubbles: true }));
  });
  await click('Open HR dashboard');
  await click('User Management');
  expect(host.textContent).toContain('Garden Office');
  expect(host.textContent).toContain('Rina');
  expect(host.textContent).not.toContain('Sophea');
  expectReadOnly();
  await click('Back to Super Admin');
  expect(host.textContent).toContain('Super Admin Console');
  expectReadOnly();
});

test.each([['ROLE_SUPER_ADMIN_VIEWER', 'Super Admin Console'], ['ROLE_HR_VIEWER', 'User Management'],
  ['ROLE_EMPLOYEE', 'Real employee'], ['ROLE_SUPER_ADMIN', 'Create HR Admin Account'],
  ['ROLE_HR_ADMIN', 'User Management']])('signed-in route for %s', async (role, label) => {
  localStorage.setItem('hrms_token', 'test');
  authService.getCurrentUser.mockResolvedValueOnce({ data: { id: 1, roles: [role] } });
  await act(async () => { root.render(<App />); });
  expect(host.textContent).toContain(label);
  if (role.endsWith('_VIEWER')) {
    expectReadOnly();
    await click('Sign Out');
    expect(localStorage.getItem('hrms_token')).toBeNull();
    expect(button('Sign in')).toBeDefined();
  } else if (role === 'ROLE_HR_ADMIN') {
    await click('Performance');
    expect(host.textContent).toContain('Submit Review');
    expect(api.defaults.adapter).toHaveBeenCalled();
  }
});
