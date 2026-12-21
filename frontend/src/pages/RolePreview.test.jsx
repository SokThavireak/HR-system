import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import App from '../App';
import api from '../services/api';
import { authService } from '../services/authService';

jest.mock('../components/ui/page-transition', () => ({ PageTransition: ({ children }) => children }));
jest.mock('../components/WorksiteMapPicker', () => ({ readOnly }) =>
  <div data-testid="worksite-map" aria-disabled={readOnly}/>);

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
  api.defaults.adapter = jest.fn(async config => {
    const site = { id: 72, name: 'Company A', active: true };
    const employee = { id: 17, firstName: 'Current', lastName: 'Employee', email: 'current@example.test',
      employeeId: '000017', accountType: 'ROLE_EMPLOYEE', worksite: site };
    const rows = {
      '/super-admin/worksites': [site], '/super-admin/users': [employee],
      '/admin/dashboard/stats': { totalEmployees: 1, pendingLeaves: 0, totalPayroll: 0, attendanceRate: 100 },
      '/admin/users': [employee], '/admin/performance': [{ id: 8, employee, overallScore: 4 }],
      '/admin/performance/8': { id: 8, employee, feedback: 'Review from API' },
    };
    return { config, data: rows[config.url] || [] };
  });
  localStorage.clear();
  jest.clearAllMocks();
  host = document.createElement('div');
  document.body.appendChild(host);
  root = createRoot(host);
});
afterEach(async () => {
  await act(async () => { root.unmount(); });
  jest.useRealTimers();
  host.remove();
  localStorage.clear();
  delete global.IS_REACT_ACT_ENVIRONMENT;
});

const button = name => [...host.querySelectorAll('button')].find(b => b.textContent.trim() === name);
const click = name => act(async () => { button(name).click(); });

async function signInThroughWelcome() {
  const advance = ms => act(() => { jest.advanceTimersByTime(ms); });
  await click('Sign in');
  for (const [tag, text, delay] of [['h1', 'WELCOME', 120], ['h2', 'HR SYSTEM', 80]]) {
    for (let count = 1; count <= text.length; count++) {
      advance(delay);
      expect(host.querySelector(tag).textContent.replace('|', '')).toBe(text.slice(0, count));
    }
  }
  advance(999);
  expect(host.querySelector('.welcome-title').textContent).toBe('WELCOME');
  expect(host.querySelector('.system-title').textContent).toBe('HR SYSTEM');
  await act(async () => { jest.advanceTimersByTime(1); });
  expect(host.querySelector('.welcome-title')).toBeNull();
}

test('viewer sign-in holds the completed welcome for one second before opening the console', async () => {
  jest.useFakeTimers();
  authService.login.mockResolvedValueOnce({ data: { token: 'test' } });
  authService.getCurrentUser.mockResolvedValueOnce({ data: { id: 1, roles: ['ROLE_SUPER_ADMIN_VIEWER'] } });
  await act(async () => { root.render(<App />); });
  await act(async () => { host.querySelector('[aria-label="Fill Super Admin Viewer login"]').click(); });
  await signInThroughWelcome();
  expect(host.textContent).toContain('Worksite & HR Provisioning');
});

test.each([
  ['Employee', 'employee@demo.example', 'TryStaff!26', 'Employee sandbox'],
])('public %s login fills both fields and never sends credentials to the API', async (label, email, password, text) => {
  jest.useFakeTimers();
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
  await signInThroughWelcome();
  expect(host.textContent).toContain(text);
  expect(authService.login).not.toHaveBeenCalled();
  expect(localStorage.length).toBe(0);
});

const requests = () => api.defaults.adapter.mock.calls.map(([config]) => config);
const signIn = async role => {
  localStorage.setItem('hrms_token', 'test');
  authService.getCurrentUser.mockResolvedValueOnce({ data: { id: 1, roles: [role] } });
  await act(async () => { root.render(<App />); });
};

test.each([
  ['Super Admin Viewer', 'super.viewer@demo.example', 'ExploreSuper!26'],
  ['HR Admin Viewer', 'hr.viewer@demo.example', 'ExploreHR!26'],
])('%s displays and fills the public demo credentials for normal sign-in', async (label, email, demoPassword) => {
  await act(async () => { root.render(<App />); });
  expect(host.querySelectorAll('[aria-label^="Fill "]')).toHaveLength(3);
  expect(host.querySelectorAll('section code')).toHaveLength(3);
  expect(host.textContent).toContain(demoPassword);
  expect(host.textContent).not.toContain('viewer@example.test');
  await act(async () => { host.querySelector('[aria-label="Fill Employee login"]').click(); });
  const password = host.querySelector('#password');
  expect(password.value).not.toBe('');
  await act(async () => { host.querySelector('[aria-label="Fill ' + label + ' login"]').click(); });
  expect(host.querySelector('#email').value).toBe(email);
  expect(password.value).toBe(demoPassword);
  expect(password.type).toBe('password');
  expect(document.activeElement).toBe(button('Sign in'));
  expect(authService.login).not.toHaveBeenCalled();
  authService.login.mockRejectedValueOnce(new Error('Invalid credentials'));
  await click('Sign in');
  expect(authService.login).toHaveBeenCalledWith(email, demoPassword);
  expect(localStorage.getItem('hrms_token')).toBeNull();
});

test('Super Admin Viewer uses existing GETs and the same disabled console and map', async () => {
  await signIn('ROLE_SUPER_ADMIN_VIEWER');
  expect(host.textContent).toContain('View only');
  expect(host.textContent).toContain('Company A');
  expect(host.textContent).toContain('current@example.test');
  expect(host.querySelector('[data-testid="worksite-map"]').getAttribute('aria-disabled')).toBe('true');
  for (const action of ['Create Worksite', 'Create HR Admin', 'Edit', 'Disable', 'Assign', 'Revoke Telegram']) {
    expect(button(action).matches(':disabled')).toBe(true);
    await click(action);
  }
  expect(requests().map(r => r.url)).toEqual(expect.arrayContaining([
    '/super-admin/worksites', '/super-admin/users', '/super-admin/corrections',
  ]));
  expect(requests().find(r => r.url === '/super-admin/corrections').headers['X-Worksite-Id']).toBe('72');
  await click('Open HR dashboard');
  await click('User Management');
  expect(host.textContent).toContain('Current Employee');
  expect(requests().find(r => r.url === '/admin/users').headers['X-Worksite-Id']).toBe('72');
  await click('Back to Super Admin');
  expect(requests().every(r => r.method === 'get')).toBe(true);
  await click('Sign Out');
  expect(localStorage.getItem('hrms_token')).toBeNull();
});

test('HR viewer loads the same HR sections and review details with GET only', async () => {
  await signIn('ROLE_HR_VIEWER');
  expect(button('Back to Super Admin')).toBeUndefined();
  expect(host.textContent).toContain('View only');
  for (const [section, path] of [
    ['User Management', 'users'], ['Department & Position', 'departments/list'],
    ['Attendance', 'attendance'], ['Leave Approvals', 'leaves'], ['Payroll', 'payroll'],
    ['Performance', 'performance'],
  ]) {
    await click(section);
    expect(host.querySelector('h1').textContent.trim()).toBe(section);
    expect(requests().some(r => r.url === '/admin/' + path)).toBe(true);
    for (const submit of host.querySelectorAll('form button[type="submit"]')) {
      expect(submit.matches(':disabled')).toBe(true);
      await act(async () => { submit.click(); });
    }
    expect(host.querySelector('button[title="Edit"],button[title="Delete"]')).toBeNull();
  }
  expect(button('Submit Review').matches(':disabled')).toBe(true);
  await act(async () => { host.querySelector('button[title="Details"]').click(); });
  expect(document.body.textContent).toContain('Review from API');
  expect(requests().every(r => r.method === 'get' && !r.headers['X-Worksite-Id'])).toBe(true);
});

test.each([['ROLE_HR_ADMIN', 'Submit Review'], ['ROLE_SUPER_ADMIN', 'Create HR Admin']])(
  'regular %s retains write controls', async (role, action) => {
    await signIn(role);
    if (role === 'ROLE_HR_ADMIN') await click('Performance');
    expect(button(action).matches(':disabled')).toBe(false);
  },
);

test('employee still opens the employee dashboard', async () => {
  await signIn('ROLE_EMPLOYEE');
  expect(host.textContent).toContain('Real employee');
});
