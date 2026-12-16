import api from './api';

export const attendanceService = {
  /* ---------- Employee endpoints ---------- */
  clockIn: (data) => api.post('/employee/attendance/clock-in', data),
  clockOut: (data) => api.post('/employee/attendance/clock-out', data),
  getMyAttendance: (from, to) =>
    api.get('/employee/attendance', { params: { from, to } }),
  getToday: () => api.get('/employee/attendance/today'),
  getMyMonthly: (month, year) =>
    api.get('/employee/attendance/monthly', { params: { month, year } }),

  /* ---------- Admin endpoints ---------- */
  getAllAttendance: (from, to, userId, page = 0, size = 10, id = null, employeeId = null) =>
    api.get('/admin/attendance', { params: { from, to, userId, page, size, id, employeeId } }),
  getUserAttendance: (userId, from, to) =>
    api.get(`/admin/attendance/employee/${userId}`, {
      params: { from, to },
    }),
  exportReport: (from, to, userId) =>
    api.get('/admin/attendance/export', {
      params: { from, to, userId },
      responseType: 'blob',
    }),
  getSummary: (userId, from, to) => api.get('/admin/attendance/summary', { params: { userId, from, to } }),
};
