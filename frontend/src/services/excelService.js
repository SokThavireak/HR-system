import api from './api';

async function downloadBlob(url, params, fallbackName) {
  const response = await api.get(url, { params, responseType: 'blob' });
  const disposition = response.headers?.['content-disposition'] || '';
  const match = disposition.match(/filename\*?=(?:UTF-8''|")?([^";\n]+)/i);
  const filename = match ? decodeURIComponent(match[1].replace(/"/g, '')) : fallbackName;
  const blob = new Blob([response.data], {
    type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  });
  const link = document.createElement('a');
  const href = URL.createObjectURL(blob);
  link.href = href;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(href), 1000);
}

export const excelService = {
  // HR Admin & selected-site Super Admin (site-scoped)
  exportSiteAttendance: (from, to) =>
    downloadBlob('/admin/excel/attendance/export', { from: from || undefined, to: to || undefined }, 'attendance.xlsx'),
  exportSitePayroll: (from, to) =>
    downloadBlob('/admin/excel/payroll/export', { from: from || undefined, to: to || undefined }, 'payroll.xlsx'),
  exportSiteEmployees: () =>
    downloadBlob('/admin/excel/employees/export', {}, 'employees.xlsx'),
  downloadEmployeeTemplate: () =>
    downloadBlob('/admin/excel/employees/template', {}, 'employee-import-template.xlsx'),
  importSiteEmployees: (file) => {
    const formData = new FormData();
    formData.append('file', file);
    return api.post('/admin/excel/employees/import', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    });
  },

  // Super Admin (selected site or all sites)
  exportSuperAdminAll: (worksiteId, from, to) =>
    downloadBlob(
      '/super-admin/excel/export',
      { worksiteId: worksiteId || undefined, from: from || undefined, to: to || undefined },
      'hrms-super-admin.xlsx'
    ),
  exportSuperAdminAttendance: (worksiteId, from, to) =>
    downloadBlob(
      '/super-admin/excel/attendance/export',
      { worksiteId: worksiteId || undefined, from: from || undefined, to: to || undefined },
      'attendance-super-admin.xlsx'
    ),
  exportSuperAdminPayroll: (worksiteId, from, to) =>
    downloadBlob(
      '/super-admin/excel/payroll/export',
      { worksiteId: worksiteId || undefined, from: from || undefined, to: to || undefined },
      'payroll-super-admin.xlsx'
    ),
  downloadSuperAdminEmployeeTemplate: () =>
    downloadBlob('/super-admin/excel/employees/template', {}, 'employee-import-template.xlsx'),
  importSuperAdminEmployees: (worksiteId, file) => {
    const formData = new FormData();
    formData.append('file', file);
    return api.post('/super-admin/excel/employees/import', formData, {
      params: { worksiteId },
      headers: { 'Content-Type': 'multipart/form-data' },
    });
  },
};
