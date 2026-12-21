import React, { useCallback, useEffect, useState } from 'react';
import api from '../services/api';

const badgeStyles = {
  OVERDUE_OPEN: 'bg-[#fee2e2] text-[#991b1b]',
  SUBMITTED_TO_HR: 'bg-[#fef3c7] text-[#92400e]',
  PENDING: 'bg-[#e0f2fe] text-[#075985]',
};

export default function WorksiteExceptionsPanel({ superAdmin = false, onOpenAction, siteId }) {
  const endpoint = superAdmin ? '/super-admin/exceptions' : '/admin/attendance/exceptions';
  const [view, setView] = useState(null);
  const [dateFilter, setDateFilter] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const { data } = await api.get(endpoint, {
        params: dateFilter ? { date: dateFilter } : {},
        headers: siteId ? { 'X-Worksite-Id': String(siteId) } : {},
      });
      setView(data);
    } catch (err) {
      setError(err.message || 'Unable to load worksite exceptions');
    } finally {
      setLoading(false);
    }
  }, [endpoint, dateFilter, siteId]);

  useEffect(() => { load(); }, [load]);

  const counts = view?.counts || { total: 0, overdueOpenShifts: 0, pendingHrCorrections: 0, pendingSuperAdminCorrections: 0 };
  const items = view?.items || [];

  return (
    <section className="mb-6 rounded-2xl bg-[#fffbf7] p-5 text-[#3d2b1f] shadow-sm">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h3 className="text-lg font-bold">Daily worksite exceptions</h3>
          <p className="text-xs text-[#735c49]">
            Scope: {view?.scopedWorksiteName || (superAdmin ? 'Selected Worksite' : 'Assigned Worksite')}
            {dateFilter ? ` · Workday ${dateFilter}` : ' · All open dates'}
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <input type="date" aria-label="Filter exceptions by workday" value={dateFilter}
            onChange={(e) => setDateFilter(e.target.value)}
            className="rounded-lg border border-[#d8c6b7] bg-white px-2.5 py-1 text-xs" />
          {dateFilter && (
            <button type="button" onClick={() => setDateFilter('')} className="text-xs text-[#63483a] underline">
              All dates
            </button>
          )}
          <button type="button" onClick={load} disabled={loading}
            className="text-sm font-semibold text-[#9a0002] disabled:opacity-50">
            {loading ? 'Refreshing…' : 'Refresh'}
          </button>
        </div>
      </div>

      <div className="my-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div className="rounded-xl border border-[#e8dcd1] bg-white p-3">
          <p className="text-xs text-[#735c49]">Total open</p>
          <p className="text-xl font-bold">{counts.total}</p>
        </div>
        <div className="rounded-xl border border-[#e8dcd1] bg-white p-3">
          <p className="text-xs text-[#735c49]">Overdue open shifts</p>
          <p className="text-xl font-bold text-[#b91c1c]">{counts.overdueOpenShifts}</p>
        </div>
        <div className="rounded-xl border border-[#e8dcd1] bg-white p-3">
          <p className="text-xs text-[#735c49]">Awaiting site HR</p>
          <p className="text-xl font-bold text-[#b45309]">{counts.pendingHrCorrections}</p>
        </div>
        <div className="rounded-xl border border-[#e8dcd1] bg-white p-3">
          <p className="text-xs text-[#735c49]">Awaiting Super Admin</p>
          <p className="text-xl font-bold text-[#0369a1]">{counts.pendingSuperAdminCorrections}</p>
        </div>
      </div>

      {error && <p role="alert" className="mb-3 text-sm text-[#9a0002]">{error}</p>}

      {!items.length ? (
        <p className="text-sm text-[#735c49]">No overdue open shifts or pending corrections in this scope.</p>
      ) : (
        <div className="max-h-80 overflow-auto">
          <table className="w-full text-left text-sm">
            <thead>
              <tr className="border-b border-[#e8dcd1] text-xs uppercase text-[#735c49]">
                <th className="py-2 pr-3">Employee</th>
                <th className="py-2 pr-3">Worksite</th>
                <th className="py-2 pr-3">Workday</th>
                <th className="py-2 pr-3">Reason</th>
                <th className="py-2 pr-3">Status</th>
                <th className="py-2 pr-3">Next owner</th>
                <th className="py-2">Action</th>
              </tr>
            </thead>
            <tbody>
              {items.map(item => (
                <tr key={item.exceptionKey} className="border-b border-[#f0e6dc]">
                  <td className="py-2.5 pr-3 font-medium">
                    {item.employeeName || item.exceptionKey} {item.employeeId && <span className="text-xs text-[#735c49]">({item.employeeId})</span>}
                  </td>
                  <td className="py-2.5 pr-3">{item.worksiteName}</td>
                  <td className="py-2.5 pr-3">{item.workday}</td>
                  <td className="py-2.5 pr-3 max-w-xs">{item.reason}</td>
                  <td className="py-2.5 pr-3">
                    <span className={`inline-flex rounded-full px-2 py-0.5 text-xs font-semibold ${badgeStyles[item.status] || 'bg-gray-100 text-gray-700'}`}>
                      {item.status}
                    </span>
                  </td>
                  <td className="py-2.5 pr-3 text-xs font-semibold">{item.nextResponsibleRole?.replace('ROLE_', '')}</td>
                  <td className="py-2.5">
                    {item.canAct ? (
                      <button type="button" onClick={() => {
                        if (onOpenAction) onOpenAction(item);
                        else document.getElementById('correction-panel')?.scrollIntoView({ behavior: 'smooth' });
                      }}
                        className="text-xs font-semibold text-[#9a0002] underline">
                        Review
                      </button>
                    ) : (
                      <span className="text-xs text-[#8b7355]">View only</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
