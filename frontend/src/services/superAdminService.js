import api from './api';

export const superAdminService = {
  listWorksites: () => api.get('/super-admin/worksites'),
  createWorksite: (data) => api.post('/super-admin/worksites', data),
  updateWorksite: (id, data) => api.put(`/super-admin/worksites/${id}`, data),
  createHrAdmin: (data) => api.post('/super-admin/hr-admins', data),
  listUnassignedUsers: () => api.get('/super-admin/users/unassigned'),
  assignUserWorksite: (userId, worksiteId) =>
    api.put(`/super-admin/users/${userId}/worksite`, { worksiteId }),
};
