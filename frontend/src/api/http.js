import axios from 'axios';
import { store, clearAuth, saveAuth } from '../store';

const api = axios.create({
  baseURL: (import.meta.env.VITE_API_URL || '/api').replace(/\/$/, ''),
  headers: { 'Content-Type': 'application/json' },
  timeout: 120000,
  withCredentials: true
});

let refreshPromise = null;

const dispatchAppEvent = (name) => {
  if (typeof window !== 'undefined') {
    window.dispatchEvent(new Event(name));
  }
};

const isAuthEndpoint = (url = '') =>
  ['/auth/login', '/auth/register', '/auth/refresh', '/auth/logout']
    .some((path) => url.includes(path));

const unwrapAuthResponse = (response) => response?.data?.data ?? response?.data;

api.interceptors.request.use((config) => {
  const token = store.getState().auth.token;
  if (token) {
    config.headers = config.headers || {};
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

api.interceptors.response.use(
  (response) => {
    const method = String(response.config?.method || 'get').toLowerCase();
    const url = response.config?.url || '';

    // Only cart mutations should announce a cart change. GET /cart must never
    // dispatch this event because the Navbar responds by fetching the cart.
    if (
      ['/post', '/put', '/patch', '/delete'].includes(`/${method}`) &&
      url.includes('/cart')
    ) {
      dispatchAppEvent('shopsphere:cart-updated');
    }

    if (
      method !== 'get' &&
      (url.includes('/orders') || url.includes('/payments/razorpay/verify'))
    ) {
      dispatchAppEvent('shopsphere:orders-updated');
      dispatchAppEvent('shopsphere:notifications-updated');
    }

    return response;
  },
  async (error) => {
    const status = error.response?.status;
    const originalRequest = error.config;
    const url = originalRequest?.url || '';

    if (
      status === 401 &&
      originalRequest &&
      !originalRequest._retry &&
      !isAuthEndpoint(url) &&
      store.getState().auth.token
    ) {
      originalRequest._retry = true;

      try {
        refreshPromise ??= api.post('/auth/refresh')
          .then((response) => {
            const data = unwrapAuthResponse(response);
            if (!data?.accessToken || !data?.user) {
              throw new Error('The refresh endpoint returned an invalid session.');
            }
            saveAuth(data.user, data.accessToken);
            return data.accessToken;
          })
          .finally(() => {
            refreshPromise = null;
          });

        const token = await refreshPromise;
        originalRequest.headers = originalRequest.headers || {};
        originalRequest.headers.Authorization = `Bearer ${token}`;
        return api(originalRequest);
      } catch (refreshError) {
        // Only a rejected/expired refresh session should sign the user out.
        const refreshStatus = refreshError.response?.status;
        if (refreshStatus === 401 || refreshStatus === 403) {
          clearAuth();
          dispatchAppEvent('shopsphere:session-expired');
        }
        return Promise.reject(refreshError);
      }
    }

    return Promise.reject(error);
  }
);

export default api;
