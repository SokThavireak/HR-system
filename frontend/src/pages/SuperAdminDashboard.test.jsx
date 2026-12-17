import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import SuperAdminDashboard from './SuperAdminDashboard';
import api from '../services/api';

jest.mock('../components/WorksiteMapPicker', () => () => null);
jest.mock('./CorrectionPanel', () => () => null);
jest.mock('./AdminDashboard', () => ({ worksite, onBack, user }) => (
  <button onClick={onBack}>{user.roles[0]} at {worksite.name}</button>
));
jest.mock('../services/superAdminService', () => ({
  superAdminService: {
    listWorksites: async () => ({ data: [
      { id: 1, name: 'East', active: true }, { id: 2, name: 'West', active: true },
      { id: 3, name: 'Closed', active: false },
    ] }),
    listAssignableUsers: async () => ({ data: [] }),
  },
}));

test('Super Admin keeps provisioning access and can open HR at a chosen active site', async () => {
  global.IS_REACT_ACT_ENVIRONMENT = true;
  const host = document.createElement('div');
  const root = createRoot(host);
  const header = async url => (await api.get(url, {
    adapter: async config => ({ config, data: {} }),
  })).config.headers['X-Worksite-Id'];
  try {
    await act(async () => {
      root.render(<SuperAdminDashboard user={{ roles: ['ROLE_SUPER_ADMIN'] }} />);
    });
    expect(host.textContent).toContain('Create HR Admin Account');
    const select = host.querySelector('[aria-label="HR worksite"]');
    expect(select.options).toHaveLength(2);
    await act(async () => {
      select.value = '2';
      select.dispatchEvent(new Event('change', { bubbles: true }));
    });
    await act(async () => {
      [...host.querySelectorAll('button')].find(b => b.textContent === 'Open HR dashboard').click();
    });
    expect(host.textContent).toBe('ROLE_SUPER_ADMIN at West');
    expect(await header('/admin/users')).toBe('2');
    expect(await header('/activity/recent')).toBe('2');
    expect(await header('/super-admin/users')).toBeUndefined();
    await act(async () => { host.querySelector('button').click(); });
    expect(await header('/admin/users')).toBeUndefined();
    expect(host.textContent).toContain('Create HR Admin Account');
  } finally {
    await act(async () => { root.unmount(); });
    delete global.IS_REACT_ACT_ENVIRONMENT;
  }
});
