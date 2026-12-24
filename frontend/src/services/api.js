import axios from 'axios';

/* Same-origin API base URL for all-in-one deployment (root vercel.json routes /api/* to backend;
   local CRA dev server proxies /api/* to http://localhost:8081 via package.json). */
const API_BASE = '/api/v1';

const api = axios.create({
  baseURL: API_BASE,
  headers: { 'Content-Type': 'application/json' },
  timeout: 60000,
});

api.interceptors.request.use((config) => {
  if (config.url?.startsWith('/telegram/mini-app/')) return config;
  const token = localStorage.getItem('hrms_token');
  if (token) config.headers.Authorization = `Bearer ${token}`;
  return config;
});

api.interceptors.response.use(
  (res) => res,
  (err) => {
    if (err.response?.status === 401 && !err.config?.url?.startsWith('/telegram/mini-app/')) {
      const hasToken = !!localStorage.getItem('hrms_token');
      const isLoginRequest = err.config?.url?.includes('/auth/login');

      localStorage.removeItem('hrms_token');
      localStorage.removeItem('hrms_user');
      localStorage.removeItem('hrms_login_time');
      localStorage.removeItem('hrms_role');

      if (hasToken && !isLoginRequest) {
        window.location.reload();
      }
    }
    // Wrap response data in an Error so .message always works
    const data = err.response?.data;
    if (data && typeof data === "object") {
      const msg = data.message || data.error || JSON.stringify(data);
      const wrap = new Error(msg);
      wrap.status = err.response?.status;
      wrap.data = data;
      return Promise.reject(wrap);
    }
    return Promise.reject(data ? new Error(String(data)) : err);
  }
);

export default api;
