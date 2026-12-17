// Fictional snapshot shared by the previews. No live user or service dependencies.
const team = [
  ['Sophea Lim', 'Design', 'Product Designer', '08:49', '17:33', 'Present', 1460, '4.6'],
  ['Dara Chan', 'Engineering', 'Developer', '08:56', '17:42', 'Present', 1820, '4.8'],
  ['Lina Kim', 'Operations', 'Coordinator', '—', '—', 'On leave', 980, '4.2'],
  ['Rith Sok', 'Engineering', 'QA Analyst', '09:24', '17:50', 'Late', 1170, '4.3'],
  ['Nita Heng', 'Design', 'Illustrator', '08:52', '17:30', 'Present', 1220, '4.5'],
  ['Bora Meas', 'Operations', 'Analyst', '08:58', '17:41', 'Present', 1350, '4.4'],
];

const sites = [
  ['Riverside Studio', 'Phnom Penh', 'Soriya Ka', '6', 'Active'],
  ['Garden Office', 'Siem Reap', 'Maly Chea', '4', 'Active'],
  ['West Workshop', 'Battambang', 'Vanna Ros', '3', 'Active'],
];

const leave = [
  ['Sophea Lim', 'Annual', '23–24 Dec', '2 days', 'Pending'],
  ['Dara Chan', 'Annual', '28 Dec', '1 day', 'Pending'],
  ['Lina Kim', 'Sick', '17 Dec', '1 day', 'Approved'],
  ['Bora Meas', 'Annual', '10–11 Dec', '2 days', 'Approved'],
];

const times = ['Employee', 'Check-in', 'Check-out', 'Status'];
const today = team.map(([name, , , start, end, status]) => [name, start, end, status]);
const sitesTable = ['Worksite', 'City', 'HR Admin', 'Employees', 'Status'];
const currency = amount => '$' + amount.toLocaleString('en-US');

export const samples = {
  super: {
    user: 'Sokha Chhay',
    scope: 'All worksites',
    stats: [['Active worksites', '3'], ['HR admins', '3'], ['Employees', '13']],
    sections: [
      ['Worksites', sitesTable, sites],
      ['HR accounts', ['HR Admin', 'Worksite', 'Email', 'Status'],
        sites.map(([site, , name], i) => [name, site, 'hr' + (i + 1) + '@example.test', 'Active'])],
      ['Assignments', ['Employee', 'Position', 'Worksite'], [
        ...team.map(([name, , position]) => [name, position, sites[0][0]]),
        ...['Rina Ly', 'Chanthy Long', 'Piseth Ouk', 'Nary Keo', 'Samnang Mao', 'Kunthea Yem', 'Vichea Nuon']
          .map((name, i) => [name, team[i % team.length][2], sites[i < 4 ? 1 : 2][0]]),
      ]],
    ],
  },
  hr: {
    user: 'Soriya Ka',
    scope: sites[0][0],
    stats: [['Employees', '6'], ['Clocked in', '5 / 6'], ['Pending leave', '2']],
    sections: [
      ['Dashboard', ['Time', 'Employee', 'Activity'], [
        ['17:50', 'Rith Sok', 'Checked out'],
        ['17:42', 'Dara Chan', 'Checked out'],
        ['17:41', 'Bora Meas', 'Checked out'],
        ['17:33', 'Sophea Lim', 'Checked out'],
        ['17:30', 'Nita Heng', 'Checked out'],
        ['15:06', 'Sophea Lim', 'Requested 2 days of annual leave'],
      ], 'Recent activity'],
      ['Employees', ['Employee', 'Department', 'Position', 'Status'],
        team.map(([name, department, position]) => [name, department, position, 'Active'])],
      ['Departments', ['Department', 'Positions', 'Employees'], ['Design', 'Engineering', 'Operations'].map(dep => {
        const members = team.filter(person => person[1] === dep);
        return [dep, members.map(person => person[2]).join(', '), String(members.length)];
      })],
      ['Attendance', times, today],
      ['Leave requests', ['Employee', 'Type', 'Dates', 'Duration', 'Status'], leave],
      ['Payroll', ['Employee', 'Period', 'Net pay', 'Status'],
        team.map(person => [person[0], 'Nov 2026', currency(person[6]), 'Paid'])],
      ['Performance', ['Employee', 'Department', 'Review period', 'Score'],
        team.map(person => [person[0], person[1], 'Q4 2026', person[7] + ' / 5'])],
    ],
  },
};
