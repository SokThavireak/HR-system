import React from 'react';
import RolePreview from './RolePreview';

// Previously issued viewer credentials can display the same fictional client previews only.
export default function RestrictedViewerPage({ user, onLogout }) {
  const role = user.roles.includes('ROLE_SUPER_ADMIN_VIEWER') ? 'ROLE_SUPER_ADMIN_VIEWER' : 'ROLE_HR_VIEWER';
  return (
    <div data-testid="restricted-viewer-screen">
      <RolePreview key={role} role={role} onExit={onLogout} exitLabel="Sign out" />
    </div>
  );
}
