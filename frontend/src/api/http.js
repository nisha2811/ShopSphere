
import axios from 'axios';
import { store, clearAuth, saveAuth } from '../store';

const api = axios.create({
  baseURL: (import.meta.env.VITE_API_URL || '/api').replace(/\/$/, ''),
  headers: {
    'Content-Type': 'application/json'
  },
  timeout: 120000,
  withCredentials: true
});

let refreshPromise = null;

const isAuthEndpoint = (url = '') =>
  url.includes('/auth/login') ||
  url.includes('/auth/register') ||
  url.includes('/auth/refresh') ||
  url.includes('/auth/logout');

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
    const method = (response.config?.method || 'get').toLowerCase();
    const url = response.config?.url || '';

    // Only cart mutations should update the cart badge.
    if (
      url.includes('/cart') &&
      ['post', 'patch', 'put', 'delete'].includes(method)
    ) {
      window.dispatchEvent(
        new Event('shopsphere:cart-updated')
      );
    }

    // Successful order creation/payment updates the order page.
    if (
      (method === 'post' && url === '/orders') ||
      (method === 'post' && url.includes('/payments/razorpay/verify'))
    ) {
      window.dispatchEvent(
        new Event('shopsphere:cart-updated')
      );

      window.dispatchEvent(
        new Event('shopsphere:orders-updated')
      );
    }

    return response;
  },

  async (error) => {
    const status = error.response?.status;
    const originalRequest = error.config;
    const url = originalRequest?.url || '';

    if (!originalRequest) {
      return Promise.reject(error);
    }

    // Never refresh authentication endpoints themselves.
    if (isAuthEndpoint(url)) {
      return Promise.reject(error);
    }

    if (
      status === 401 &&
      !originalRequest._retry &&
      store.getState().auth.token
    ) {
      originalRequest._retry = true;

      try {
        if (!refreshPromise) {
          refreshPromise = api.post('/auth/refresh')
            .then((response) => {
              const data = response.data?.data;

              if (!data?.accessToken || !data?.user) {
                throw new Error('Invalid refresh response');
              }

              saveAuth(data.user, data.accessToken);

              return data.accessToken;
            })
            .finally(() => {
              refreshPromise = null;
            });
        }

        const token = await refreshPromise;

        originalRequest.headers =
          originalRequest.headers || {};

        originalRequest.headers.Authorization =
          `Bearer ${token}`;

        return api(originalRequest);

      } catch (refreshError) {
        clearAuth();
        return Promise.reject(refreshError);
      }
    }

    if (status === 401) {
      clearAuth();
    }

    return Promise.reject(error);
  }
);

export default api;
