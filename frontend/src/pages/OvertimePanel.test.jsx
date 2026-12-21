import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import OvertimePanel from './OvertimePanel';
import ShiftTemplates, { SchedulePicker } from './ShiftTemplates';
import DayRequests from './DayRequests';
import WorkSchedulePanel from './WorkSchedulePanel';
import api from '../services/api';

jest.mock('../services/api', () => ({ get: jest.fn(), post: jest.fn() }));

let host, root;
beforeEach(() => {
  global.IS_REACT_ACT_ENVIRONMENT = true;
  host = document.createElement('div');
  document.body.appendChild(host);
  root = createRoot(host);
  api.get.mockResolvedValue({ data: [] });
  api.post.mockResolvedValue({ data: {} });
});
afterEach(() => {
  act(() => root.unmount());
  host.remove();
  jest.clearAllMocks();
});

async function submit(values) {
  const form = host.querySelector('form');
  Object.entries(values).forEach(([name, value]) => { form.elements.namedItem(name).value = value; });
  expect(form.checkValidity()).toBe(true);
  await act(async () => { form.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true })); });
}

test('HR selects the deadline for an overnight shift', async () => {
  await act(async () => { root.render(<WorkSchedulePanel />); });
  await submit({ employeeId: '900010', startDate: '2026-12-18', startTime: '22:00',
    endDate: '2026-12-19', endTime: '06:00', boundary: 'inclusive' });
  expect(api.post).toHaveBeenCalledWith('/admin/schedules', expect.objectContaining({
    cutoffInclusive: true, graceMinutes: 30, endTime: '06:00'
  }));
});

test('employee requests extra minutes for the shift workday', async () => {
  await act(async () => { root.render(<OvertimePanel employee />); });
  await submit({ workday: '2026-12-18', minutes: '90', reason: 'Inventory' });
  expect(api.post).toHaveBeenCalledWith('/employee/overtime',
    { workday: '2026-12-18', minutes: 90, reason: 'Inventory' });
});

test.each(['APPROVED', 'REJECTED'])('HR explicitly confirms %s', async status => {
  api.get.mockResolvedValueOnce({ data: [{ id: 9, minutes: 90, status: 'PENDING', reason: 'Inventory' }] });
  await act(async () => { root.render(<OvertimePanel />); });
  expect(host.querySelector('select').value).toBe('');
  await submit({ status, note: 'Reviewed' });
  expect(api.post).toHaveBeenCalledWith('/admin/overtime/9/decision', { status, note: 'Reviewed' });
});

test('template saves workweek, two periods and holiday multipliers', async () => {
  api.post.mockImplementationOnce((path, body) => Promise.resolve({ data: { ...body, id: 7 } }));
  await act(async () => { root.render(<ShiftTemplates />); });
  await act(async () => { host.querySelector('input[type=checkbox]').click(); });
  await submit({ name: 'Office', holidays: '2026-12-25', holidayRate: '3', weekendRate: '2' });
  expect(api.post).toHaveBeenCalledWith('/admin/shift-templates', expect.objectContaining({
    lunchStart: '12:00', lunchEnd: '13:00', weekdays: '12345', lateGrace: '15', holidayRate: '3'
  }));
  expect(host.textContent).toContain('Office');
});

test('staff form copies a template into individual time fields', async () => {
  api.get.mockResolvedValueOnce({data: [{id: 9, name: 'Sales', startTime: '09:00:00', endTime: '18:00:00'}]});
  const set = jest.fn();
  await act(async () => { root.render(<SchedulePicker form={{}} setForm={set} />); });
  const select = host.querySelector('select');
  await act(async () => {
    select.value = '9';
    select.dispatchEvent(new Event('change', {bubbles: true}));
  });
  expect(set).toHaveBeenCalledWith({shiftTemplateId: 9, workStartTime:'09:00', workEndTime:'18:00'});
});

test.each(['PAID','UNPAID'])('site HR chooses %s for an outing', async status => {
  api.get.mockImplementation(path => Promise.resolve({data: path === '/admin/outings'
    ? [{id: 4, employeeId: '900010', status: 'PENDING', departure: '14:00', arrival: '15:00'}] : []}));
  await act(async () => { root.render(<DayRequests employee={false} />); });
  await submit({status, note:'Confirmed'});
  expect(api.post).toHaveBeenCalledWith('/admin/outings/4/decision', {status, note:'Confirmed'});
});

test('employee sees missed return, template and automatic overtime', async () => {
  api.get.mockImplementation(path => Promise.resolve({data: path.endsWith('/routine') ? {name:'Office'}
    : path.endsWith('/missing-returns') ? [{id: 3, date:'2026-12-18'}] : []}));
  await act(async () => { root.render(<DayRequests employee />); });
  expect(host.textContent).toContain('Missing check-in after lunch');
  expect(host.textContent).toContain('My overtime');
  expect(host.querySelector('[name=minutes]')).toBeNull();
});
