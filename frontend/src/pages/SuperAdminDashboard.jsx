import CorrectionPanel from "./CorrectionPanel";
import WorksiteExceptionsPanel from "./WorksiteExceptionsPanel";
import WorksiteMapPicker from "../components/WorksiteMapPicker";
import React, { useEffect, useState, useCallback } from 'react';
import { superAdminService } from '../services/superAdminService';
import { excelService } from '../services/excelService';
import api from '../services/api';
import AdminDashboard from './AdminDashboard';

export default function SuperAdminDashboard({ user, onLogout }) {
  const isReadOnly = user.roles.includes('ROLE_SUPER_ADMIN_VIEWER');
  const [worksites, setWorksites] = useState([]);
  const [selectedSite, setSelectedSite] = useState(null);
  const [siteId, setSiteId] = useState('');

  React.useLayoutEffect(() => {
    if (!selectedSite) return;
    const interceptor = api.interceptors.request.use(config => {
      if (/^\/(admin|activity)\//.test(config.url)) {
        config.headers['X-Worksite-Id'] = String(selectedSite.id);
      }
      return config;
    });
    return () => api.interceptors.request.eject(interceptor);
  }, [selectedSite]);
  const [unassigned, setUnassigned] = useState([]);
  const [statusMsg, setStatusMsg] = useState('');
  const [errorMsg, setErrorMsg] = useState('');
  const [exportSiteId, setExportSiteId] = useState('');
  const [exportFrom, setExportFrom] = useState('');
  const [exportTo, setExportTo] = useState('');
  const [exportBusy, setExportBusy] = useState(false);
  const superImportRef = React.useRef(null);

  const runSuperExport = async (kind) => {
    setErrorMsg('');
    setStatusMsg('');
    setExportBusy(true);
    try {
      const sid = exportSiteId ? Number(exportSiteId) : undefined;
      if (kind === 'all') await excelService.exportSuperAdminAll(sid, exportFrom, exportTo);
      else if (kind === 'attendance') await excelService.exportSuperAdminAttendance(sid, exportFrom, exportTo);
      else if (kind === 'template') await excelService.downloadSuperAdminEmployeeTemplate();
      else await excelService.exportSuperAdminPayroll(sid, exportFrom, exportTo);
      setStatusMsg(kind === 'template' ? 'Employee import template downloaded.' : 'Excel export downloaded.');
    } catch (err) {
      setErrorMsg(err.message || 'Failed to export Excel data');
    } finally {
      setExportBusy(false);
    }
  };

  const handleSuperImport = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    if (!exportSiteId) {
      setErrorMsg('Select a specific active worksite in Worksite scope before importing employees.');
      return;
    }
    setErrorMsg('');
    setStatusMsg('');
    setExportBusy(true);
    try {
      const { data } = await excelService.importSuperAdminEmployees(Number(exportSiteId), file);
      const summary = `Import complete: ${data.created} created, ${data.updated} updated, ${data.skipped} skipped.`;
      setStatusMsg(data.errors?.length ? `${summary} ${data.errors[0]}` : summary);
      loadData();
    } catch (err) {
      setErrorMsg(err.message || 'Failed to import Excel file');
    } finally {
      setExportBusy(false);
    }
  };
  const [siteForm, setSiteForm] = useState({ name: '', latitude: '', longitude: '', geofenceRadiusMeters: '100' });
  const [hrForm, setHrForm] = useState({ firstName: '', lastName: '', email: '', password: '', worksiteId: '', expiresOn: '' });
  const [hrAdmins, setHrAdmins] = useState([]);
  const [hrDateMap, setHrDateMap] = useState({});
  const [assignMap, setAssignMap] = useState({});

  const loadData = useCallback(async () => {
    try {
      const [sitesRes, unassignedRes, hrRes] = await Promise.all([
        superAdminService.listWorksites(),
        superAdminService.listAssignableUsers(),
        superAdminService.listHrAdmins().catch(() => ({ data: [] })),
      ]);
      setWorksites(sitesRes.data || []);
      setUnassigned(unassignedRes.data || []);
      setHrAdmins(hrRes.data || []);
    } catch (err) {
      setErrorMsg(err.message || 'Failed to load Super Admin data');
    }
  }, []);

  useEffect(() => {
    loadData();
  }, [loadData]);

  const handleCreateSite = async (e) => {
    e.preventDefault();
    if (isReadOnly) return;
    setErrorMsg('');
    setStatusMsg('');
    try {
      const save = siteForm.id
        ? data => superAdminService.updateWorksite(siteForm.id, data)
        : superAdminService.createWorksite;
      await save({
        name: siteForm.name,
        latitude: Number(siteForm.latitude),
        longitude: Number(siteForm.longitude),
        geofenceRadiusMeters: Number(siteForm.geofenceRadiusMeters || 100),
      });
      setSiteForm({ name: '', latitude: '', longitude: '', geofenceRadiusMeters: '100' });
      setStatusMsg(siteForm.id ? 'Worksite updated.' : 'Worksite created.');
      loadData();
    } catch (err) {
      setErrorMsg(err.message || 'Failed to create worksite');
    }
  };

  const handleCreateHr = async (e) => {
    e.preventDefault();
    if (isReadOnly) return;
    setErrorMsg('');
    setStatusMsg('');
    try {
      await superAdminService.createHrAdmin({
        ...hrForm,
        worksiteId: Number(hrForm.worksiteId),
        expiresOn: hrForm.expiresOn || null,
      });
      setHrForm({ firstName: '', lastName: '', email: '', password: '', worksiteId: '', expiresOn: '' });
      setStatusMsg('HR Admin account created and assigned to worksite.');
      loadData();
    } catch (err) {
      setErrorMsg(err.message || 'Failed to create HR Admin');
    }
  };

  const handleUpdateHrAccess = async (hrId, payload, okMsg) => {
    if (isReadOnly) return;
    setErrorMsg('');
    setStatusMsg('');
    try {
      await superAdminService.updateHrAdminAccess(hrId, payload);
      setStatusMsg(okMsg);
      loadData();
    } catch (err) {
      setErrorMsg(err.message || 'Failed to update HR Admin access');
    }
  };

  const handleAssignUser = async (userId) => {
    if (isReadOnly) return;
    const worksiteId = assignMap[userId];
    if (!worksiteId) return;
    setErrorMsg('');
    setStatusMsg('');
    try {
      await superAdminService.assignUserWorksite(userId, Number(worksiteId));
      setStatusMsg('Worksite assigned.');
      loadData();
    } catch (err) {
      setErrorMsg(err.message || 'Failed to assign worksite');
    }
  };

  if (selectedSite) {
    return <AdminDashboard key={selectedSite.id} user={user} onLogout={onLogout}
      worksite={selectedSite} onBack={() => { setSelectedSite(null); loadData(); }} />;
  }

  const activeSites = worksites.filter(site => site.active);
  const target = activeSites.find(site => String(site.id) === siteId) || activeSites[0];
  return (
    <div className="min-h-screen p-6" style={{ background: '#efe6dd', color: '#3d2b1f' }}>
      <div className="mx-auto max-w-5xl space-y-6">
        <div className="flex items-center justify-between rounded-2xl p-6 shadow-md" style={{ background: '#fffbf7' }}>
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider" style={{ color: '#9a0002' }}>
              Super Admin Console {isReadOnly && <span className="ml-2 rounded-full bg-[#f4e5df] px-3 py-1 normal-case">View only</span>}
            </p>
            <h1 className="text-2xl font-bold">Worksite &amp; HR Provisioning</h1>
            <p className="text-sm" style={{ color: '#8b7355' }}>
              Signed in as {user?.firstName} {user?.lastName} ({user?.email})
            </p>
          </div>
          <button
            type="button"
            onClick={onLogout}
            className="rounded-xl px-5 py-2.5 text-sm font-semibold text-white cursor-pointer"
            style={{ background: '#9a0002' }}
          >
            Sign Out
          </button>
        </div>

        {statusMsg && (
          <div className="rounded-xl border border-green-300 bg-green-50 px-4 py-3 text-sm text-green-800">
            {statusMsg}
          </div>
        )}
        {errorMsg && (
          <div className="rounded-xl border border-red-300 bg-red-50 px-4 py-3 text-sm text-red-800">
            {errorMsg}
          </div>
        )}

        <section className="flex flex-wrap items-center gap-4 rounded-2xl bg-[#fffbf7] p-6 shadow-md">
          <div className="mr-auto">
            <h2 className="text-lg font-bold">HR management</h2>
            <p className="text-sm text-[#705442]">{target
              ? (isReadOnly ? 'View employees, attendance, leave, payroll and reviews.' : 'Manage employees, attendance, leave, payroll and reviews.')
              : 'Create or enable a worksite to open its HR dashboard.'}</p>
          </div>
          {target && <>
            <select aria-label="HR worksite" value={target.id} onChange={e => setSiteId(e.target.value)}
              className="max-w-full rounded-xl border border-[#d9cabc] bg-white px-3 py-2.5 text-sm">
              {activeSites.map(site => <option key={site.id} value={site.id}>{site.name}</option>)}
            </select>
            <button type="button" onClick={() => setSelectedSite(target)}
              className="rounded-xl bg-[#9a0002] px-5 py-2.5 text-sm font-semibold text-white">Open HR dashboard</button>
          </>}
        </section>

        {!isReadOnly && (
          <section className="rounded-2xl bg-[#fffbf7] p-6 shadow-md">
            <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
              <div>
                <h2 className="text-lg font-bold">Excel Data Export &amp; Import</h2>
                <p className="text-sm text-[#705442]">Export attendance, payroll salary, or full data (.xlsx), or import employees into a selected worksite.</p>
              </div>
            </div>
            <input ref={superImportRef} type="file" accept=".xlsx" onChange={handleSuperImport} className="hidden" />
            <div className="flex flex-wrap items-end gap-3">
              <label className="flex flex-col gap-1 text-xs font-semibold">
                Worksite scope
                <select value={exportSiteId} onChange={e => setExportSiteId(e.target.value)}
                  className="rounded-xl border border-[#d9cabc] bg-white px-3 py-2 text-sm font-normal">
                  <option value="">All worksites</option>
                  {worksites.map(site => <option key={site.id} value={site.id}>{site.name}</option>)}
                </select>
              </label>
              <label className="flex flex-col gap-1 text-xs font-semibold">
                From date
                <input type="date" value={exportFrom} onChange={e => setExportFrom(e.target.value)}
                  className="rounded-xl border border-[#d9cabc] bg-white px-3 py-2 text-sm font-normal" />
              </label>
              <label className="flex flex-col gap-1 text-xs font-semibold">
                To date
                <input type="date" value={exportTo} onChange={e => setExportTo(e.target.value)}
                  className="rounded-xl border border-[#d9cabc] bg-white px-3 py-2 text-sm font-normal" />
              </label>
              <button type="button" disabled={exportBusy} onClick={() => runSuperExport('attendance')}
                className="rounded-xl border border-[#d9cabc] bg-white px-4 py-2 text-sm font-semibold text-[#3d2b1f] hover:bg-[#f7efe7] cursor-pointer">
                {exportBusy ? 'Working…' : 'Attendance (.xlsx)'}
              </button>
              <button type="button" disabled={exportBusy} onClick={() => runSuperExport('payroll')}
                className="rounded-xl border border-[#d9cabc] bg-white px-4 py-2 text-sm font-semibold text-[#3d2b1f] hover:bg-[#f7efe7] cursor-pointer">
                {exportBusy ? 'Working…' : 'Payroll & Salary (.xlsx)'}
              </button>
              <button type="button" disabled={exportBusy} onClick={() => runSuperExport('all')}
                className="rounded-xl bg-[#9a0002] px-4 py-2 text-sm font-semibold text-white cursor-pointer">
                {exportBusy ? 'Working…' : 'Export All Data (.xlsx)'}
              </button>
              <button type="button" disabled={exportBusy} onClick={() => runSuperExport('template')}
                className="rounded-xl border border-[#d9cabc] bg-white px-4 py-2 text-sm font-semibold text-[#3d2b1f] hover:bg-[#f7efe7] cursor-pointer">
                Template (.xlsx)
              </button>
              <button type="button" disabled={exportBusy} onClick={() => {
                if (!exportSiteId) {
                  setErrorMsg('Select a specific active worksite in Worksite scope before importing employees.');
                  return;
                }
                superImportRef.current?.click();
              }}
                className="rounded-xl border border-[#9a0002] bg-white px-4 py-2 text-sm font-semibold text-[#9a0002] hover:bg-[#faf0ee] cursor-pointer">
                Import Excel (.xlsx)
              </button>
            </div>
          </section>
        )}
        <div className="grid grid-cols-1 gap-6 md:grid-cols-2">
          <div className="rounded-2xl p-6 shadow-md" style={{ background: '#fffbf7' }}>
            <h2 className="mb-4 text-lg font-bold">{siteForm.id ? 'Edit Worksite' : 'Create Worksite'}</h2>
            <form onSubmit={handleCreateSite}>
              <fieldset disabled={isReadOnly} className="min-w-0 space-y-3 disabled:[&_button]:cursor-not-allowed disabled:[&_button]:opacity-60">
              <input
                className="w-full rounded-lg border px-3 py-2 text-sm"
                placeholder="Worksite name (e.g., HR Main Office)"
                value={siteForm.name}
                onChange={(e) => setSiteForm({ ...siteForm, name: e.target.value })}
                required
              />
              <WorksiteMapPicker readOnly={isReadOnly}
                latitude={siteForm.latitude}
                longitude={siteForm.longitude}
                onSelect={(lat, lng) =>
                  setSiteForm((prev) => ({ ...prev, latitude: String(lat), longitude: String(lng) }))
                }
              />
              <div className="grid grid-cols-2 gap-3">
                <input
                  className="w-full rounded-lg border px-3 py-2 text-sm"
                  type="number"
                  step="any"
                  placeholder="Latitude (-90..90)"
                  value={siteForm.latitude}
                  onChange={(e) => setSiteForm({ ...siteForm, latitude: e.target.value })}
                  required
                />
                <input
                  className="w-full rounded-lg border px-3 py-2 text-sm"
                  type="number"
                  step="any"
                  placeholder="Longitude (-180..180)"
                  value={siteForm.longitude}
                  onChange={(e) => setSiteForm({ ...siteForm, longitude: e.target.value })}
                  required
                />
              </div>
              <p className="text-sm">Attendance requires distance plus GPS uncertainty within 100 metres.</p>
              <button
                type="submit"
                className="w-full rounded-xl py-2.5 text-sm font-semibold text-white cursor-pointer"
                style={{ background: '#9a0002' }}
              >
                {siteForm.id ? 'Save changes' : 'Create Worksite'}
              </button>
              {siteForm.id && <button type="button" className="text-sm" onClick={() =>
                setSiteForm({ name: '', latitude: '', longitude: '' })}>Cancel edit</button>}
              </fieldset>
            </form>
            <div className="mt-5 space-y-2">
              <h3 className="text-xs font-semibold uppercase" style={{ color: '#8b7355' }}>
                Existing Worksites ({worksites.length})
              </h3>
              {worksites.map((s) => (
                <div key={s.id} className="flex items-center justify-between rounded-lg border px-3 py-2 text-xs">
                  <span className="font-semibold">{s.name}</span>
                  <button disabled={isReadOnly} onClick={() => setSiteForm(s)} className="font-semibold text-[#9a0002] disabled:opacity-50">Edit</button>
                  <button disabled={isReadOnly} className="rounded border px-2 py-1 disabled:opacity-50" onClick={async () => {
                    try {
                      await superAdminService.updateWorksite(s.id, { active: !s.active });
                      setStatusMsg(s.active ? 'Worksite disabled.' : 'Worksite enabled.');
                      await loadData();
                    } catch (error) { setErrorMsg(error.message); }
                  }}>{s.active ? 'Disable' : 'Enable'}</button>
                </div>
              ))}
            </div>
          </div>

          <div className="rounded-2xl p-6 shadow-md" style={{ background: '#fffbf7' }}>
            <h2 className="mb-4 text-lg font-bold">Create HR Admin Account</h2>
            <form onSubmit={handleCreateHr}>
              <fieldset disabled={isReadOnly} className="min-w-0 space-y-3 disabled:[&_button]:cursor-not-allowed disabled:[&_button]:opacity-60">
              <div className="grid grid-cols-2 gap-3">
                <input
                  className="w-full rounded-lg border px-3 py-2 text-sm"
                  placeholder="First name"
                  value={hrForm.firstName}
                  onChange={(e) => setHrForm({ ...hrForm, firstName: e.target.value })}
                  required
                />
                <input
                  className="w-full rounded-lg border px-3 py-2 text-sm"
                  placeholder="Last name"
                  value={hrForm.lastName}
                  onChange={(e) => setHrForm({ ...hrForm, lastName: e.target.value })}
                  required
                />
              </div>
              <input
                className="w-full rounded-lg border px-3 py-2 text-sm"
                type="email"
                placeholder="HR email"
                value={hrForm.email}
                onChange={(e) => setHrForm({ ...hrForm, email: e.target.value })}
                required
              />
              <input
                className="w-full rounded-lg border px-3 py-2 text-sm"
                type="password"
                placeholder="Initial password"
                value={hrForm.password}
                onChange={(e) => setHrForm({ ...hrForm, password: e.target.value })}
                required
              />
              <select
                className="w-full rounded-lg border px-3 py-2 text-sm"
                value={hrForm.worksiteId}
                onChange={(e) => setHrForm({ ...hrForm, worksiteId: e.target.value })}
                required
              >
                <option value="">Select worksite...</option>
                {worksites.filter(s => s.active).map((s) => (
                    <option key={s.id} value={s.id}>
                    {s.name}
                  </option>
                ))}
              </select>
              <label className="block text-xs font-semibold text-[#705442]">
                Access expiry date (optional — restricts account when expired)
                <input
                  className="mt-1 w-full rounded-lg border px-3 py-2 text-sm font-normal text-[#3d2b1f]"
                  type="date"
                  value={hrForm.expiresOn}
                  onChange={(e) => setHrForm({ ...hrForm, expiresOn: e.target.value })}
                />
              </label>
              <button
                type="submit"
                className="w-full rounded-xl py-2.5 text-sm font-semibold text-white cursor-pointer"
                style={{ background: '#9a0002' }}
              >
                Create HR Admin
              </button>
              </fieldset>
            </form>
            {!isReadOnly && hrAdmins.length > 0 && (
              <div className="mt-5 space-y-2">
                <h3 className="text-xs font-semibold uppercase" style={{ color: '#8b7355' }}>
                  HR Admin Access &amp; Expiry ({hrAdmins.length})
                </h3>
                {hrAdmins.map((h) => (
                  <div key={h.id} className="space-y-2 rounded-lg border p-3 text-xs">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <span className="font-semibold">{h.firstName} {h.lastName}</span> ({h.email})
                        <p className="text-[11px] text-[#705442]">
                          {h.worksiteName || 'Unassigned'} · {h.accessExpiresAt ? `Expires ${new Date(h.accessExpiresAt).toLocaleDateString()}` : 'Unlimited'}
                        </p>
                      </div>
                      <span className={`rounded-full px-2 py-0.5 text-[11px] font-semibold ${h.expired ? 'bg-red-100 text-red-700' : 'bg-emerald-100 text-emerald-700'}`}>
                        {h.expired ? 'Expired · Restricted' : 'Active'}
                      </span>
                    </div>
                    <div className="flex flex-wrap items-center gap-1.5">
                      <button type="button" onClick={() => handleUpdateHrAccess(h.id, { extendDays: 30 }, `Approved +30 days for ${h.email}.`)}
                        className="rounded border border-emerald-300 bg-emerald-50 px-2 py-1 font-semibold text-emerald-700 cursor-pointer">+30d</button>
                      <button type="button" onClick={() => handleUpdateHrAccess(h.id, { extendDays: 90 }, `Approved +90 days for ${h.email}.`)}
                        className="rounded border border-emerald-300 bg-emerald-50 px-2 py-1 font-semibold text-emerald-700 cursor-pointer">+90d</button>
                      <input type="date" value={hrDateMap[h.id] || ''} onChange={e => setHrDateMap({ ...hrDateMap, [h.id]: e.target.value })}
                        className="rounded border px-2 py-1 text-[11px]" />
                      <button type="button" onClick={() => {
                        if (!hrDateMap[h.id]) return setErrorMsg('Choose an expiry date first.');
                        handleUpdateHrAccess(h.id, { expiresOn: hrDateMap[h.id] }, `Updated expiry date for ${h.email}.`);
                      }} className="rounded border px-2 py-1 font-semibold cursor-pointer">Set date</button>
                      <button type="button" onClick={() => handleUpdateHrAccess(h.id, { removeExpiry: true }, `Removed expiry (unlimited) for ${h.email}.`)}
                        className="rounded border px-2 py-1 cursor-pointer">Unlimited</button>
                      {!h.expired && (
                        <button type="button" onClick={() => handleUpdateHrAccess(h.id, { restrictNow: true }, `Restricted HR Admin ${h.email}.`)}
                          className="rounded border border-red-300 bg-red-50 px-2 py-1 font-semibold text-red-700 cursor-pointer">Restrict</button>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>
        </div>

        <div className="rounded-2xl p-6 shadow-md" style={{ background: '#fffbf7' }}>
          {target && <div key={target.id}>
            <h2 className="mb-3 font-bold">Attendance · {target.name}</h2>
            <WorksiteExceptionsPanel superAdmin siteId={target.id} />
            <CorrectionPanel review readOnly={isReadOnly} siteId={target.id} />
          </div>}
          <h2 className="mb-3 mt-6 text-lg font-bold">Site assignments ({unassigned.length})</h2>
          {unassigned.length === 0 ? (
            <p className="text-sm" style={{ color: '#8b7355' }}>
              Create an HR account to start assigning employees.
            </p>
          ) : (
            <div className="space-y-2">
              {unassigned.map((u) => (
                <div key={u.id} className="flex flex-wrap items-center justify-between gap-3 rounded-lg border p-3 text-sm">
                  <div>
                    <p className="font-semibold">
                      {u.firstName} {u.lastName} ({u.email})
                    </p>
                    <p className="text-xs" style={{ color: '#8b7355' }}>
                      {u.accountType === 'ROLE_EMPLOYEE' ? 'Employee' : 'Site HR'} &middot; {u.worksite?.name || "Needs assignment"}
                    </p>
                  </div>
                  <fieldset disabled={isReadOnly} className="flex min-w-0 flex-wrap items-center gap-2 disabled:opacity-60">
                    <select
                      className="rounded-lg border px-2 py-1.5 text-xs"
                      value={assignMap[u.id] || ''}
                      onChange={(e) => setAssignMap({ ...assignMap, [u.id]: e.target.value })}
                    >
                      <option value="">Choose worksite...</option>
                      {worksites.filter(s => s.active).map((s) => (
                    <option key={s.id} value={s.id}>
                          {s.name}
                        </option>
                      ))}
                    </select>
                    <button
                      type="button"
                      onClick={() => handleAssignUser(u.id)}
                      className="rounded-lg px-3 py-1.5 text-xs font-semibold text-white cursor-pointer"
                      style={{ background: '#9a0002' }}
                    >
                      Assign
                    </button>
                    {u.accountType === 'ROLE_EMPLOYEE' && <button type="button" className="rounded-lg border px-3 py-1.5 text-xs"
                      onClick={async () => {
                        const reason = window.prompt('After verifying employee identity, record the recovery reason to revoke Telegram access.');
                        if (!reason?.trim()) return;
                        try {
                          await superAdminService.revokeTelegram(u.id, reason);
                          setStatusMsg('Telegram access revoked. The employee can now link again.');
                        } catch (error) { setErrorMsg(error.message); }
                      }}>Revoke Telegram</button>}
                  </fieldset>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
