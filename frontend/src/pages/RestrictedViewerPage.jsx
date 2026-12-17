import React from 'react';
import AdminDashboard from './AdminDashboard';
import SuperAdminDashboard from './SuperAdminDashboard';

export default function RestrictedViewerPage({ user, onLogout }) {
  if (user.roles.includes('ROLE_SUPER_ADMIN_VIEWER')) {
    return <SuperAdminDashboard user={user} onLogout={onLogout} />;
  }
  if (user.roles.includes('ROLE_HR_VIEWER')) {
    return <AdminDashboard user={user} onLogout={onLogout} />;
  }
  return null;
}
