import React from "react";

/**
 * Restricted landing screen for ROLE_HR_VIEWER accounts.
 * Preserves the backend's ROLE_HR_ADMIN authorization requirement by never
 * rendering admin controls or triggering any /api/v1/admin/** or /api/v1/activity/** requests.
 */
export default function RestrictedViewerPage({ user, onLogout }) {
  const fullName = [user?.firstName, user?.lastName].filter(Boolean).join(" ") || "HR Viewer";

  const handleSignOut = () => {
    if (typeof onLogout === "function") {
      onLogout();
      return;
    }
    localStorage.removeItem("hrms_token");
    localStorage.removeItem("hrms_user");
    localStorage.removeItem("hrms_login_time");
    localStorage.removeItem("hrms_role");
    window.history.replaceState(null, "", "/");
    window.location.assign("/");
  };

  return (
    <div
      className="flex min-h-screen items-center justify-center p-6"
      style={{ background: "#efe6dd" }}
      data-testid="restricted-viewer-screen"
    >
      <div
        className="w-full max-w-lg rounded-2xl p-8 shadow-lg text-center"
        style={{ background: "#fffbf7", border: "1px solid #e8ddd0" }}
      >
        <div
          className="mx-auto mb-5 flex h-16 w-16 items-center justify-center rounded-full"
          style={{ background: "#fef3c7", color: "#b45309" }}
        >
          <svg
            width="28"
            height="28"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            strokeWidth="2"
            strokeLinecap="round"
            strokeLinejoin="round"
          >
            <rect x="3" y="11" width="18" height="11" rx="2" ry="2" />
            <path d="M7 11V7a5 5 0 0110 0v4" />
          </svg>
        </div>

        <span
          className="inline-block rounded-full px-3 py-1 text-xs font-semibold tracking-wide mb-3"
          style={{ background: "#f5efe8", color: "#8b7355", border: "1px solid #e8ddd0" }}
        >
          ROLE_HR_VIEWER · RESTRICTED ACCESS
        </span>

        <h1 className="text-2xl font-bold mb-2" style={{ color: "#3d2b1f" }}>
          Restricted Access
        </h1>

        <p className="text-sm leading-relaxed mb-5" style={{ color: "#5c4033" }}>
          Your account has the <strong>HR Viewer</strong> role. Administrative dashboards and HR
          management controls require <strong>HR Administrator (ROLE_HR_ADMIN)</strong> privileges.
          Viewer workspace permissions are currently disabled pending policy confirmation from the
          system owner.
        </p>

        <div
          className="rounded-xl p-4 mb-6 text-left text-xs space-y-1.5"
          style={{ background: "#f5efe8", border: "1px solid #e8ddd0", color: "#5c4033" }}
        >
          <div>
            <span className="font-semibold" style={{ color: "#8b7355" }}>Signed in as: </span>
            <span className="font-semibold" style={{ color: "#3d2b1f" }}>{fullName}</span>
          </div>
          {user?.email && (
            <div>
              <span className="font-semibold" style={{ color: "#8b7355" }}>Email: </span>
              <span>{user.email}</span>
            </div>
          )}
          <div>
            <span className="font-semibold" style={{ color: "#8b7355" }}>Role: </span>
            <span>ROLE_HR_VIEWER</span>
          </div>
        </div>

        <button
          type="button"
          onClick={handleSignOut}
          className="w-full rounded-xl px-6 py-2.5 text-sm font-semibold text-white cursor-pointer transition-opacity hover:opacity-90"
          style={{ background: "#9a0002" }}
        >
          Sign Out
        </button>
      </div>
    </div>
  );
}
