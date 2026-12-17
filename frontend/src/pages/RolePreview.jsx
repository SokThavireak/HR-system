import React, { useState } from 'react';
import {
  ArrowLeft, ArrowUpDown, ArrowUp, ArrowDown, Building2, BriefcaseBusiness, CalendarDays,
  Clock, Eye, House, MapPin, Search, ShieldCheck, Users, Wallet, ChartColumn
} from 'lucide-react';
import { samples } from './previewData';
import { clientDemos } from './clientDemo';

const roles = [
  { key: 'super', name: 'Super Admin', icon: ShieldCheck },
  { key: 'hr', name: 'HR Admin', icon: BriefcaseBusiness },
];
const sectionIcons = {
  Worksites: MapPin, 'HR accounts': ShieldCheck, Assignments: Users, Dashboard: House,
  Employees: Users, Departments: Building2, Attendance: Clock, 'Leave requests': CalendarDays,
  Payroll: Wallet, Performance: ChartColumn,
};

export function PreviewChoices({ onSelect, onFill }) {
  return (
    <section aria-label="Client preview" className="mt-6 border-t border-[#ccbbaa] pt-5">
      <div className="flex items-center justify-between gap-2">
        <h3 className="font-semibold text-sm text-[#3d2b1f]">Client demo accounts</h3>
        <span className="text-xs font-medium text-[#705442]">Sample data only</span>
      </div>
      <div className="mt-2 divide-y divide-[#e3d5c9] rounded-xl border border-[#d9cabc] bg-[#fffbf7] px-3">
        {clientDemos.map(demo => (
          <div key={demo.email} className="flex items-center justify-between gap-2 py-2.5 text-xs text-[#493224]">
            <div className="min-w-0 space-y-0.5">
              <p className="font-bold">{demo.label} <span className="font-normal text-[#705442]">· {demo.destination === 'hr' ? 'Read only' : 'Interactive'}</span></p>
              <p className="break-all">Email <strong className="select-all font-medium">{demo.email}</strong></p>
              <p>Password <code className="select-all font-semibold">{demo.password}</code></p>
            </div>
            <button type="button" aria-label={'Fill ' + demo.label + ' login'} onClick={() => onFill(demo)}
              className="shrink-0 rounded-lg bg-[#f4e5df] px-3 py-2.5 font-semibold text-[#8b080b] hover:bg-[#edd2ca] focus-visible:ring-2 focus-visible:ring-primary">Fill in</button>
          </div>
        ))}
      </div>
      <p className="mt-2 text-xs text-[#705442]">Choose Fill in, then Sign in. Demo changes reset on exit.</p>
      <p className="mt-4 flex items-center gap-1.5 text-xs font-semibold text-[#705442]"><Eye size={15}/>Quick read-only previews</p>
      <div className="mt-3 grid grid-cols-2 gap-2.5">
        {roles.map(({ key, name, icon: Icon }) => (
          <button key={key} type="button" onClick={() => onSelect(key)}
            className="flex min-h-12 items-center justify-center gap-2 rounded-xl border border-[#ccbbaa] bg-[#fffbf7] px-1 py-3 text-xs font-semibold text-[#841b1b] transition-colors hover:border-[#9a0002] hover:bg-white focus-visible:ring-2 focus-visible:ring-primary sm:text-sm">
            <Icon size={18} aria-hidden="true"/>{name}
          </button>
        ))}
      </div>
    </section>
  );
}

const badge = {
  Active: 'bg-emerald-50 text-emerald-800', Approved: 'bg-emerald-50 text-emerald-800',
  Present: 'bg-emerald-50 text-emerald-800', Paid: 'bg-emerald-50 text-emerald-800',
  'On leave': 'bg-blue-50 text-blue-800', Pending: 'bg-amber-50 text-amber-900', Late: 'bg-amber-50 text-amber-900',
};
const collator = new Intl.Collator('en', { numeric: true, sensitivity: 'base' });

export function RecordTable({ section }) {
  const [label, columns, rows, title] = section;
  const [search, setSearch] = useState('');
  const [sort, setSort] = useState({ index: -1, direction: 1 });
  const term = search.trim().toLowerCase();
  const filtered = rows.filter(row => row.join(' ').toLowerCase().includes(term));
  if (sort.index >= 0) {
    const value = row => row[sort.index].replace(/[$,]/g, '');
    filtered.sort((a, b) => sort.direction * collator.compare(value(a), value(b)));
  }
  return (
    <section className="overflow-hidden rounded-2xl border border-[#e2d4c7] bg-[#fffcf9] shadow-sm">
      <div className="flex flex-col justify-between gap-3 px-5 py-5 sm:flex-row sm:items-center">
        <div>
          <h2 className="text-lg font-bold">{title || label}</h2>
          <p className="text-xs text-[#725847]" aria-live="polite">{filtered.length} of {rows.length} records</p>
        </div>
        <label className="flex items-center gap-2 rounded-xl border border-[#d9cabc] bg-white px-3 focus-within:ring-2 focus-within:ring-primary">
          <Search size={16} className="shrink-0 text-[#856d5a]" />
          <input className="w-full min-w-0 bg-transparent py-2 text-sm outline-none" type="search" placeholder="Search records"
            aria-label="Search records" value={search} onChange={e => setSearch(e.target.value)} />
        </label>
      </div>
      <div className="overflow-x-auto">
        <table className="w-full whitespace-nowrap text-left text-sm">
          <thead className="bg-[#f5efe8] text-xs text-[#705442]"><tr>
            {columns.map((column, index) => {
              const active = sort.index === index;
              const SortIcon = !active ? ArrowUpDown : sort.direction === 1 ? ArrowUp : ArrowDown;
              return (
                <th key={column} scope="col" aria-sort={!active ? 'none' : sort.direction === 1 ? 'ascending' : 'descending'}>
                  <button type="button" className="flex w-full items-center gap-2 px-5 py-3 font-semibold hover:text-primary"
                    onClick={() => setSort({ index, direction: active ? -sort.direction : 1 })}>
                    {column}<SortIcon size={13} aria-hidden="true"/>
                  </button>
                </th>
              );
            })}
          </tr></thead>
          <tbody className="divide-y divide-[#eee4db]">
            {filtered.map(row => (
              <tr key={row[0]} className="hover:bg-[#faf3ed]">
                {row.map((cell, index) => (
                  <td key={columns[index]} className="px-5 py-4 tabular-nums first:font-semibold">
                    {columns[index] === 'Status'
                      ? <span className={'inline-flex items-center gap-1.5 rounded-full px-2.5 py-1 text-xs font-semibold ' + badge[cell]}><span className="h-1.5 w-1.5 rounded-full bg-current"/>{cell}</span>
                      : cell}
                  </td>
                ))}
              </tr>
            ))}
            {!filtered.length && <tr><td colSpan={columns.length} className="p-8 text-center">
              No matching records. <button className="font-semibold text-primary underline" onClick={() => setSearch('')}>Clear search</button>
            </td></tr>}
          </tbody>
        </table>
      </div>
    </section>
  );
}

// Preview navigation is local. No credentials, real users or authenticated dashboard services.
export default function RolePreview({ role, onChange, onExit, exitLabel = 'Back to sign in' }) {
  const [index, setIndex] = useState(0);
  const model = samples[role];
  const current = roles.find(option => option.key === role);
  if (!current) return null;
  return (
    <div className="min-h-screen bg-[#efe6dd] text-[#3d2b1f]">
      <header className="flex flex-wrap items-center justify-between gap-3 border-b border-[#ddcec0] bg-[#fffbf7] px-4 py-3 md:px-8">
        <div className="flex items-center gap-2 text-sm font-semibold text-primary">
          <Eye size={18}/> Client preview <span className="text-xs font-normal text-[#785b45]">· Read-only sample data</span>
        </div>
        <button onClick={onExit} className="flex items-center gap-2 text-sm font-semibold hover:underline"><ArrowLeft size={16}/>{exitLabel}</button>
      </header>
      <div className="mx-auto flex max-w-[1440px] flex-col gap-5 p-4 md:flex-row md:p-7">
        <aside className="shrink-0 rounded-2xl bg-[#8b080b] p-4 text-white md:w-56 md:self-start">
          <div className="mb-4 flex items-center gap-2 px-1 text-xl font-bold"><House size={21}/>HRMS</div>
          <select aria-label="Preview role" value={role} onChange={e => onChange(e.target.value)}
            className="w-full rounded-xl bg-white px-3 py-2.5 text-sm font-semibold text-[#730b0d]">
            {roles.map(item => <option value={item.key} key={item.key}>{item.name}</option>)}
          </select>
          <nav aria-label="Preview sections" className="mt-4 flex gap-1 overflow-x-auto md:flex-col">
            {model.sections.map(([name], i) => {
              const Icon = sectionIcons[name];
              return <button key={name} onClick={() => setIndex(i)} aria-current={index === i ? 'page' : undefined}
                className={'flex shrink-0 items-center gap-2.5 whitespace-nowrap rounded-xl px-3 py-3 text-sm font-medium ' +
                  (index === i ? 'bg-white/20 text-white' : 'text-white/85 hover:bg-white/10')}>
                <Icon size={17}/>{name}
              </button>;
            })}
          </nav>
        </aside>
        <main className="min-w-0 flex-1 space-y-5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <p className="text-xs font-semibold uppercase tracking-wider text-primary">{current.name} · {model.scope}</p>
              <h1 className="mt-1 text-2xl font-bold tracking-tight md:text-3xl">{model.sections[index][0]}</h1>
            </div>
            <div className="text-sm font-medium">{model.user}<p className="text-xs text-[#735844]">17 Dec 2026</p></div>
          </div>
          <dl className="grid grid-cols-3 gap-2 sm:gap-4">
            {model.stats.map(([label, value], i) => (
              <div key={label} className="rounded-2xl border border-[#e3d5c9] bg-[#fffbf7] p-3 sm:p-5">
                <dt className="flex items-center justify-between gap-1 text-xs font-medium text-[#705442] sm:text-sm">{label}
                  <StatIcon role={role} index={i}/></dt>
                <dd className="mt-2 text-xl font-bold tracking-tight text-primary sm:text-3xl">{value}</dd>
              </div>
            ))}
          </dl>
          <RecordTable key={index} section={model.sections[index]} />
        </main>
      </div>
    </div>
  );
}

function StatIcon({ role, index }) {
  const Icon = (role === 'super' ? [MapPin, ShieldCheck, Users] : [Users, Clock, CalendarDays])[index];
  return <Icon className="hidden text-primary lg:block" size={17} aria-hidden="true"/>;
}
