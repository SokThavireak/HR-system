import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import OvertimePanel from './OvertimePanel';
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
