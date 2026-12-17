// Public examples for the login page. These are never sent to the HR API.
export const clientDemos = [
  { label: 'Super Admin Viewer', email: 'super.viewer@demo.example', password: 'ViewSuper!26', destination: 'ROLE_SUPER_ADMIN_VIEWER' },
  { label: 'HR Admin Viewer', email: 'hr.viewer@demo.example', password: 'ViewHR!26', destination: 'ROLE_HR_VIEWER' },
  { label: 'Employee', email: 'employee@demo.example', password: 'TryStaff!26', destination: 'employee-demo' },
];

export const exampleEmployee = {
  id: 'sample', employeeId: '000107', email: clientDemos.find(demo => demo.destination === 'employee-demo').email, roles: ['ROLE_EMPLOYEE'],
  firstName: 'Sophea', lastName: 'Lim', department: 'Design', position: 'Product Designer',
  hireDate: '2023-06-12', worksite: { name: 'Riverside Studio' }, baseSalary: 1800,
  workStartTime: '09:00', workHoursPerDay: 8, workingDaysPerMonth: 22,
  ilLeaveEntitlement: 18, ilLeaveUsed: 6, sickLeaveEntitlement: 7, sickLeaveUsed: 1,
  specialLeaveEntitlement: 0, specialLeaveUsed: 0,
};

// A new instance per sign-in. No network, storage, Telegram binding or device GPS.
export function createEmployeeDemo() {
  let today = null;
  let leaves = [
    { id: 1, leaveType: 'IL', startDate: '2026-09-08', endDate: '2026-09-11', totalDays: 4, reason: 'Vacation', status: 'APPROVED' },
    { id: 2, leaveType: 'SICK', startDate: '2026-10-12', endDate: '2026-10-12', totalDays: 1, reason: 'Rest day', status: 'APPROVED' },
  ];
  const ok = data => Promise.resolve({ data });
  return {
    getToday: () => ok(today),
    getDashboardSummary: () => ok({
      presentDays: today ? 13 : 12, lateDays: 1, absentDays: 0, totalHours: 96, overtimeHours: 2,
      attendanceRate: 100, lastPaySlip: 1460, leaveBalance: { ilRemaining: 12, sickRemaining: 6, specialRemaining: 0 },
    }),
    getMyLeaves: () => ok(leaves),
    getPaySlips: () => ok([{ id: 1, payPeriodStart: '2026-11-01', payPeriodEnd: '2026-11-30', grossSalary: 1800, netSalary: 1460, status: 'PAID' }]),
    getPerformance: () => ok([{ id: 1, reviewPeriodStart: '2026-10-01', reviewPeriodEnd: '2026-12-31',
      qualityScore: 5, productivityScore: 4, overallScore: 4.6, feedback: 'Clear handoffs and thoughtful designs.' }]),
    clockIn() {
      today = { clockInTime: new Date().toISOString(), checkInWorksiteName: 'Riverside Studio', checkInDistanceMeters: 12 };
      return ok(today);
    },
    clockOut() {
      today = { ...today, clockOutTime: new Date().toISOString(), checkOutWorksiteName: 'Riverside Studio', checkOutDistanceMeters: 8 };
      return ok(today);
    },
    async requestLeave(request) {
      const totalDays = 1 + (Date.parse(request.endDate) - Date.parse(request.startDate)) / 86400000;
      if (!(totalDays >= 1)) throw new Error('Choose an end date on or after the start date.');
      leaves = [{ ...request, totalDays, id: leaves.length + 1, status: 'PENDING' }, ...leaves];
    },
    async cancelLeave(id) {
      leaves = leaves.map(row => row.id === id ? { ...row, status: 'CANCELLED' } : row);
    },
    updateProfile: profile => ok(profile),
  };
}
