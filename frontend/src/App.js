import React, { useState, useEffect, useCallback } from 'react';
import LoginPage from './pages/LoginPage';
import { clientDemos, exampleEmployee } from './pages/clientDemo';
import AdminDashboard from './pages/AdminDashboard';
import EmployeeDashboard from './pages/EmployeeDashboard';
import RestrictedViewerPage from './pages/RestrictedViewerPage';
import SuperAdminDashboard from './pages/SuperAdminDashboard';
import TelegramMiniAppPage from './pages/TelegramMiniAppPage';
import LoadingPage from './components/ui/loading-page';
import ProtectedRoute from './components/ProtectedRoute';
import { authService } from './services/authService';

const isTelegramMiniAppRoute = ['/telegram', '/mini-app'].includes(window.location.pathname.replace(/\/$/, ''));

const viewerRoles = ['ROLE_SUPER_ADMIN_VIEWER', 'ROLE_HR_VIEWER'];

const normalizeRoles = (roles) =>
  (roles || []).map((r) => (typeof r === 'object' ? r.name : r)).filter(Boolean);

const clearSessionStorage = () => {
  localStorage.removeItem('hrms_token');
  localStorage.removeItem('hrms_user');
  localStorage.removeItem('hrms_login_time');
  localStorage.removeItem('hrms_role');
};

export default function App() {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);
  const [loadingPage, setLoadingPage] = useState(false);
  const [preview, setPreview] = useState(null);

  const handleLogout = useCallback(() => {
    clearSessionStorage();
    setUser(null);
    setLoadingPage(false);
    if (window.location.pathname !== '/') {
      window.history.replaceState(null, '', '/');
    }
  }, []);

  useEffect(() => {
    if (isTelegramMiniAppRoute) return;
    const token = localStorage.getItem('hrms_token');
    const loginTime = localStorage.getItem('hrms_login_time');
    const role = localStorage.getItem('hrms_role');

    if (token) {
      // Check expiry: admin = 8 hours
      if (loginTime && role === 'admin') {
        const elapsed = Date.now() - Number(loginTime);
        const eightHours = 8 * 60 * 60 * 1000;
        if (elapsed > eightHours) {
          clearSessionStorage();
          setLoading(false);
          return;
        }
      }

      authService.getCurrentUser()
        .then((response) => {
          const u = { ...response.data, roles: normalizeRoles(response.data?.roles) };
          const isAdmin = u.roles.some(role => ['ROLE_HR_ADMIN', 'ROLE_SUPER_ADMIN'].includes(role));
          const isViewer = !isAdmin && u.roles.some(role => viewerRoles.includes(role));
          localStorage.setItem('hrms_user', JSON.stringify(u));
          localStorage.setItem('hrms_role', isAdmin ? 'admin' : isViewer ? 'viewer' : 'employee');
          setUser(u);
        })
        .catch(() => {
          clearSessionStorage();
          setUser(null);
        })
        .finally(() => setLoading(false));
    } else {
      setLoading(false);
    }
  }, []);


  if (isTelegramMiniAppRoute) {
    return <TelegramMiniAppPage />;
  }

  if (loading) return (
    <div className="flex h-screen items-center justify-center bg-background">
      <div className="flex h-14 w-14 items-center justify-center rounded-2xl bg-primary/10">
        <div className="h-7 w-7 animate-spin rounded-full border-3 border-primary/20 border-t-primary" />
      </div>
    </div>
  );

  if (loadingPage) return <LoadingPage />;

  if (!user && preview === 'employee-demo') return (
    <EmployeeDashboard demo user={exampleEmployee} onLogout={() => setPreview(null)} />
  );

  if (!user && viewerRoles.includes(preview)) {
    const demo = clientDemos.find(item => item.destination === preview);
    const viewer = { roles: [preview], firstName: demo.label.replace(' Viewer', ''), lastName: 'Viewer', email: demo.email };
    return <RestrictedViewerPage user={viewer} onLogout={() => setPreview(null)} />;
  }

  if (!user) return (
    <LoginPage
      onPreview={setPreview}
      onLogin={(data) => {
        const normalized = { ...data, roles: normalizeRoles(data?.roles) };
        setLoadingPage(true);
        try {
          localStorage.setItem('hrms_user', JSON.stringify(normalized));
          localStorage.setItem('hrms_login_time', String(Date.now()));
          const isAdmin = normalized.roles.some(role => ['ROLE_HR_ADMIN', 'ROLE_SUPER_ADMIN'].includes(role));
          const isViewer = !isAdmin && normalized.roles.some(role => viewerRoles.includes(role));
          localStorage.setItem('hrms_role', isAdmin ? 'admin' : isViewer ? 'viewer' : 'employee');
        } catch (e) {}
        setTimeout(() => {
          setUser(normalized);
          setLoadingPage(false);
        }, 400);
      }}
    />
  );

  const roles = normalizeRoles(user.roles);
  const isSuperAdmin = roles.includes('ROLE_SUPER_ADMIN');
  const isHrAdmin = !isSuperAdmin && roles.includes('ROLE_HR_ADMIN');
  const isViewer = !isSuperAdmin && !isHrAdmin && roles.some(role => viewerRoles.includes(role));
  const isEmployee = !isSuperAdmin && !isHrAdmin && !isViewer && roles.includes('ROLE_EMPLOYEE');
  const sessionKey = `${user.id || user.email || 'user'}-${roles.join(',')}`;

  if (isSuperAdmin) {
    return (
      <ProtectedRoute user={user} allowedRoles={['ROLE_SUPER_ADMIN']} onLogout={handleLogout}>
        <SuperAdminDashboard key={sessionKey} user={user} onLogout={handleLogout} />
      </ProtectedRoute>
    );
  }

  if (isHrAdmin) {
    return (
      <ProtectedRoute user={user} allowedRoles={['ROLE_HR_ADMIN']} onLogout={handleLogout}>
        <AdminDashboard key={sessionKey} user={user} onLogout={handleLogout} />
      </ProtectedRoute>
    );
  }

  if (isViewer) {
    return (
      <ProtectedRoute user={user} allowedRoles={viewerRoles} onLogout={handleLogout}>
        <RestrictedViewerPage key={sessionKey} user={user} onLogout={handleLogout} />
      </ProtectedRoute>
    );
  }

  if (isEmployee) {
    return (
      <ProtectedRoute user={user} allowedRoles={['ROLE_EMPLOYEE']} onLogout={handleLogout}>
        <EmployeeDashboard key={sessionKey} user={user} onLogout={handleLogout} />
      </ProtectedRoute>
    );
  }

  return (
    <ProtectedRoute user={user} allowedRoles={['ROLE_HR_ADMIN', 'ROLE_EMPLOYEE']} onLogout={handleLogout}>
      {null}
    </ProtectedRoute>
  );
}
