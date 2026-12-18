import React, { useState } from 'react';
import { ArrowUpDown, ArrowUp, ArrowDown, Search } from 'lucide-react';
import { clientDemos } from './clientDemo';

// Published demo accounts only. Viewers sign in through the normal HR API.
const shortcuts = [
  { label: 'Super Admin Viewer', email: 'super.viewer@demo.example', password: 'ExploreSuper!26' },
  { label: 'HR Admin Viewer', email: 'hr.viewer@demo.example', password: 'ExploreHR!26' },
  ...clientDemos,
];

export function PreviewChoices({ onFill }) {
  return (
    <section aria-label="Portfolio demo accounts" className="mt-6 border-t border-[#ccbbaa] pt-5">
      <h3 className="font-semibold text-sm text-[#3d2b1f]">Portfolio demo accounts</h3>
      <p className="mt-1 text-xs text-[#705442]">Choose Fill in, then Sign in. Both viewer accounts are read-only.</p>
      <div className="mt-2 divide-y divide-[#e3d5c9] rounded-xl border border-[#d9cabc] bg-[#fffbf7] px-3">
        {shortcuts.map(account => (
          <div key={account.email} className="flex items-center justify-between gap-2 py-2.5 text-xs text-[#493224]">
            <div className="min-w-0 space-y-0.5">
              <p className="font-bold">{account.label} <span className="font-normal text-[#705442]">· {account.destination === 'employee-demo' ? 'Demo' : 'View only'}</span></p>
              <p className="select-all break-all">{account.email}</p>
              <p>Password <code className="select-all font-semibold">{account.password}</code></p>
            </div>
            <button type="button" aria-label={'Fill ' + account.label + ' login'} onClick={() => onFill(account)}
              className="shrink-0 rounded-lg bg-[#f4e5df] px-3 py-2.5 font-semibold text-[#8b080b] hover:bg-[#edd2ca] focus-visible:ring-2 focus-visible:ring-primary">Fill in</button>
          </div>
        ))}
      </div>
      <p className="mt-2 text-xs text-[#705442]">The Employee demo uses sample data and resets on exit.</p>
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
