import api from './api';

export const superAdminService = {
  listWorksites: () => api.get('/super-admin/worksites'),
  createWorksite: (data) => api.post('/super-admin/worksites', data),
  updateWorksite: (id, data) => api.put(`/super-admin/worksites/${id}`, data),
  createHrAdmin: (data) => api.post('/super-admin/hr-admins', data),
  listHrAdmins: () => api.get('/super-admin/hr-admins'),
  updateHrAdminAccess: (id, data) => api.put(`/super-admin/hr-admins/${id}/access`, data),
  listAssignableUsers: () => api.get('/super-admin/users'),
  revokeTelegram: (id, reason) => api.post('/super-admin/users/' + id + '/revoke-telegram', { reason }),
  assignUserWorksite: (userId, worksiteId) =>
    api.put(`/super-admin/users/${userId}/worksite`, { worksiteId }),
};
