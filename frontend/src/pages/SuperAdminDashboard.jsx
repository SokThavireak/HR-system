import React, { useEffect, useState, useCallback } from 'react';
import { superAdminService } from '../services/superAdminService';

export default function SuperAdminDashboard({ user, onLogout }) {
  const [worksites, setWorksites] = useState([]);
  const [unassigned, setUnassigned] = useState([]);
  const [statusMsg, setStatusMsg] = useState('');
  const [errorMsg, setErrorMsg] = useState('');
  const [siteForm, setSiteForm] = useState({ name: '', latitude: '', longitude: '', geofenceRadiusMeters: '100' });
  const [hrForm, setHrForm] = useState({ firstName: '', lastName: '', email: '', password: '', worksiteId: '' });
  const [assignMap, setAssignMap] = useState({});

  const loadData = useCallback(async () => {
    try {
      const [sitesRes, unassignedRes] = await Promise.all([
        superAdminService.listWorksites(),
        superAdminService.listUnassignedUsers(),
      ]);
      setWorksites(sitesRes.data || []);
      setUnassigned(unassignedRes.data || []);
    } catch (err) {
      setErrorMsg(err.message || 'Failed to load Super Admin data');
    }
  }, []);

  useEffect(() => {
    loadData();
  }, [loadData]);

  const handleCreateSite = async (e) => {
    e.preventDefault();
    setErrorMsg('');
    setStatusMsg('');
    try {
      await superAdminService.createWorksite({
        name: siteForm.name,
        latitude: Number(siteForm.latitude),
        longitude: Number(siteForm.longitude),
        geofenceRadiusMeters: Number(siteForm.geofenceRadiusMeters || 100),
      });
      setSiteForm({ name: '', latitude: '', longitude: '', geofenceRadiusMeters: '100' });
      setStatusMsg('Worksite created.');
      loadData();
    } catch (err) {
      setErrorMsg(err.message || 'Failed to create worksite');
    }
  };

  const handleCreateHr = async (e) => {
    e.preventDefault();
    setErrorMsg('');
    setStatusMsg('');
    try {
      await superAdminService.createHrAdmin({
        ...hrForm,
        worksiteId: Number(hrForm.worksiteId),
      });
      setHrForm({ firstName: '', lastName: '', email: '', password: '', worksiteId: '' });
      setStatusMsg('HR Admin account created and assigned to worksite.');
      loadData();
    } catch (err) {
      setErrorMsg(err.message || 'Failed to create HR Admin');
    }
  };

  const handleAssignUser = async (userId) => {
    const worksiteId = assignMap[userId];
    if (!worksiteId) return;
    setErrorMsg('');
    setStatusMsg('');
    try {
      await superAdminService.assignUserWorksite(userId, Number(worksiteId));
      setStatusMsg('Employee worksite assigned.');
      loadData();
    } catch (err) {
      setErrorMsg(err.message || 'Failed to assign worksite');
    }
  };

  return (
    <div className="min-h-screen p-6" style={{ background: '#efe6dd', color: '#3d2b1f' }}>
      <div className="mx-auto max-w-5xl space-y-6">
        <div className="flex items-center justify-between rounded-2xl p-6 shadow-md" style={{ background: '#fffbf7' }}>
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider" style={{ color: '#9a0002' }}>
              Super Admin Console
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

        <div className="grid grid-cols-1 gap-6 md:grid-cols-2">
          <div className="rounded-2xl p-6 shadow-md" style={{ background: '#fffbf7' }}>
            <h2 className="mb-4 text-lg font-bold">Create Worksite</h2>
            <form onSubmit={handleCreateSite} className="space-y-3">
              <input
                className="w-full rounded-lg border px-3 py-2 text-sm"
                placeholder="Worksite name (e.g., Riverside Campus)"
                value={siteForm.name}
                onChange={(e) => setSiteForm({ ...siteForm, name: e.target.value })}
                required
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
              <input
                className="w-full rounded-lg border px-3 py-2 text-sm"
                type="number"
                step="any"
                max="100"
                min="1"
                placeholder="Geofence radius (metres, max 100)"
                value={siteForm.geofenceRadiusMeters}
                onChange={(e) => setSiteForm({ ...siteForm, geofenceRadiusMeters: e.target.value })}
                required
              />
              <button
                type="submit"
                className="w-full rounded-xl py-2.5 text-sm font-semibold text-white cursor-pointer"
                style={{ background: '#9a0002' }}
              >
                Create Worksite
              </button>
            </form>
            <div className="mt-5 space-y-2">
              <h3 className="text-xs font-semibold uppercase" style={{ color: '#8b7355' }}>
                Existing Worksites ({worksites.length})
              </h3>
              {worksites.map((s) => (
                <div key={s.id} className="flex items-center justify-between rounded-lg border px-3 py-2 text-xs">
                  <span className="font-semibold">{s.name}</span>
                  <span style={{ color: '#8b7355' }}>Radius: {s.geofenceRadiusMeters}m</span>
                </div>
              ))}
            </div>
          </div>

          <div className="rounded-2xl p-6 shadow-md" style={{ background: '#fffbf7' }}>
            <h2 className="mb-4 text-lg font-bold">Create HR Admin Account</h2>
            <form onSubmit={handleCreateHr} className="space-y-3">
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
                {worksites.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name}
                  </option>
                ))}
              </select>
              <button
                type="submit"
                className="w-full rounded-xl py-2.5 text-sm font-semibold text-white cursor-pointer"
                style={{ background: '#9a0002' }}
              >
                Create HR Admin
              </button>
            </form>
          </div>
        </div>

        <div className="rounded-2xl p-6 shadow-md" style={{ background: '#fffbf7' }}>
          <h2 className="mb-3 text-lg font-bold">Unassigned Users ({unassigned.length})</h2>
          {unassigned.length === 0 ? (
            <p className="text-sm" style={{ color: '#8b7355' }}>
              All accounts are assigned to a worksite.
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
                      Roles: {(u.roles || []).join(', ')}
                    </p>
                  </div>
                  <div className="flex items-center gap-2">
                    <select
                      className="rounded-lg border px-2 py-1.5 text-xs"
                      value={assignMap[u.id] || ''}
                      onChange={(e) => setAssignMap({ ...assignMap, [u.id]: e.target.value })}
                    >
                      <option value="">Choose worksite...</option>
                      {worksites.map((s) => (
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
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
