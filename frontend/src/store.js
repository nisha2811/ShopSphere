import { configureStore, createSlice } from '@reduxjs/toolkit';

const AUTH_STORAGE_KEY = 'shopsphere_auth_session';

function readStoredAuth() {
  try {
    const raw = sessionStorage.getItem(AUTH_STORAGE_KEY);
    if (!raw) return { user: null, token: null };
    const parsed = JSON.parse(raw);
    if (!parsed?.user || typeof parsed?.token !== 'string' || !parsed.token) {
      return { user: null, token: null };
    }
    return { user: parsed.user, token: parsed.token };
  } catch {
    return { user: null, token: null };
  }
}

function persistAuth(user, token) {
  try {
    if (user && token) {
      sessionStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify({ user, token }));
    } else {
      sessionStorage.removeItem(AUTH_STORAGE_KEY);
    }
  } catch {
    // Authentication still works in memory if browser storage is unavailable.
  }
}

const auth = createSlice({
  name: 'auth',
  initialState: readStoredAuth(),
  reducers: {
    setAuth: (state, action) => {
      state.user = action.payload.user;
      state.token = action.payload.token;
    },
    clearAuth: (state) => {
      state.user = null;
      state.token = null;
    }
  }
});

export const store = configureStore({
  reducer: {
    auth: auth.reducer
  }
});

export const { setAuth, clearAuth: clearAuthAction } = auth.actions;

export function saveAuth(user, token) {
  persistAuth(user, token);
  store.dispatch(setAuth({ user, token }));
}

export function clearAuth() {
  persistAuth(null, null);
  store.dispatch(clearAuthAction());
}
