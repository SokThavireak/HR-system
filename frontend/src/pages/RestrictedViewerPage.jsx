import React, { useState } from 'react';
import RolePreview from './RolePreview';

// Previously issued viewer credentials can display the same fictional client previews only.
export default function RestrictedViewerPage({ onLogout }) {
  const [role, setRole] = useState('hr');
  return (
    <div data-testid="restricted-viewer-screen">
      <RolePreview key={role} role={role} onChange={setRole} onExit={onLogout} exitLabel="Sign out" />
    </div>
  );
}
