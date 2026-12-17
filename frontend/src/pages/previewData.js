// Fictional snapshot shared by the previews. No live user or service dependencies.
const team = [
  ['Sophea Lim', 'Design', 'Product Designer', '08:49', '17:33', 'Present', 1460, '4.6'],
  ['Dara Chan', 'Engineering', 'Developer', '08:56', '17:42', 'Present', 1820, '4.8'],
  ['Lina Kim', 'Operations', 'Coordinator', '—', '—', 'On leave', 980, '4.2'],
  ['Rith Sok', 'Engineering', 'QA Analyst', '09:24', '17:50', 'Late', 1170, '4.3'],
  ['Nita Heng', 'Design', 'Illustrator', '08:52', '17:30', 'Present', 1220, '4.5'],
  ['Bora Meas', 'Operations', 'Analyst', '08:58', '17:41', 'Present', 1350, '4.4'],
];

export const demoSites = ['Riverside Studio', 'Garden Office', 'West Workshop']
  .map((name, index) => ({ id: index + 1, name, active: true }));

const hrNames = ['Soriya Ka', 'Maly Chea', 'Vanna Ros'];
const names = [team.map(row => row[0]), ['Rina Ly', 'Chanthy Long', 'Piseth Ouk', 'Nary Keo'],
  ['Samnang Mao', 'Kunthea Yem', 'Vichea Nuon']];

function person(name, worksite, id, accountType) {
  const [firstName, lastName] = name.split(' ');
  return { id, firstName, lastName, accountType, roles: [accountType], worksite, active: true,
    employeeId: String(id).padStart(6, '0'), email: name.toLowerCase().replace(' ', '.') + '@example.test' };
}

export const demoAssignments = demoSites.flatMap((site, i) => [
  person(hrNames[i], site, 900 + i, 'ROLE_HR_ADMIN'),
  ...names[i].map((name, j) => ({
    ...person(name, site, site.id * 100 + j + 1, 'ROLE_EMPLOYEE'),
    department: team[j][1], position: team[j][2], baseSalary: team[j][6] + 100,
    hireDate: '2024-05-06', workStartTime: '09:00', workHoursPerDay: 8, workingDaysPerMonth: 22,
    ilLeaveEntitlement: 18, ilLeaveUsed: 2, sickLeaveEntitlement: 7, sickLeaveUsed: 1,
  })),
]);

// Match the existing dashboards' read methods. No HTTP client or write operations.
export function viewerData(site = demoSites[0]) {
  const users = demoAssignments.filter(u => u.accountType === 'ROLE_EMPLOYEE' && u.worksite.id === site.id);
  const day = new Date().toISOString().slice(0, 10);
  const monthStart = day.slice(0, 7) + '-01';
  const departments = [...new Set(users.map(u => u.department))].map((name, i) => ({ id: i + 1, name }));
  const positions = users.map(u => ({ id: u.id, title: u.position,
    department: departments.find(d => d.name === u.department), minSalary: 900, maxSalary: 2200 }));
  const attendance = users.flatMap((user, i) => {
    const [, , , start, end, status] = team[i];
    if (status === 'On leave') return [];
    return { id: user.id, user, date: day, clockInTime: day + 'T' + start, clockOutTime: day + 'T' + end,
      hoursWorked: 8, overtimeHours: 0, status: status.toUpperCase(), lateMinutes: status === 'Late' ? 24 : 0 };
  });
  const leaves = users.slice(0, 3).map((user, i) => ({ id: user.id, user, startDate: day, endDate: day,
    totalDays: 1, leaveType: i === 2 ? 'SICK' : 'IL', status: i === 2 ? 'APPROVED' : 'PENDING',
    reason: i === 2 ? 'Sick leave' : 'Family event', createdAt: day + 'T08:30:00' }));
  const payrolls = users.map(user => ({ id: user.id, user, payPeriodStart: monthStart, payPeriodEnd: day,
    baseSalary: user.baseSalary, grossSalary: user.baseSalary, netSalary: user.baseSalary - 100,
    totalDeductions: 100, taxDeduction: 100, status: 'PAID', paymentDate: day }));
  const reviews = users.map((employee, i) => ({ id: employee.id, employee, createdAt: day + 'T10:00:00',
    reviewPeriodStart: monthStart, reviewPeriodEnd: day, overallScore: Number(team[i][7]),
    qualityScore: 5, productivityScore: 4, communicationScore: 5, teamworkScore: 4, punctualityScore: 4,
    goals: 'Lead the next team workshop', feedback: 'Clear handovers and consistent delivery.' }));
  const activity = attendance.map(({ id, user, clockInTime }) => ({
    id, timestamp: clockInTime, type: 'ATTENDANCE', message: user.firstName + ' ' + user.lastName + ' checked in',
  }));
  const response = data => Promise.resolve({ data });
  const record = rows => id => response(rows.find(row => row.id === id));
  return {
    getDashboardStats: () => response({
      totalEmployees: users.length, pendingLeaves: leaves.filter(l => l.status === 'PENDING').length,
      totalPayroll: payrolls.reduce((sum, p) => sum + p.netSalary, 0),
      attendanceRate: Math.round(100 * attendance.length / users.length),
      departmentBreakdown: departments.map(({ name }) => ({
        department: name, count: users.filter(u => u.department === name).length,
      })),
    }),
    getRecentActivity: () => response(activity), getAllActivity: () => response(activity),
    getDepartmentList: () => response(departments), getPositionList: () => response(positions),
    getUsers: (search = '') => response(users.filter(u =>
      [u.firstName, u.lastName, u.email, u.employeeId].join(' ').toLowerCase().includes(search.toLowerCase()))),
    getAllAttendance: () => response(attendance),
    getLeaves: status => response(leaves.filter(l => l.status === status)), getLeave: record(leaves),
    getPayrolls: () => response([...payrolls]), getPayroll: record(payrolls),
    getReviews: () => response([...reviews]), getReview: record(reviews),
    getEmployeePerformance: id => response(reviews.filter(r => r.employee.employeeId === id)),
  };
}
