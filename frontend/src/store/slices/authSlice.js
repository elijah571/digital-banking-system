import { createSlice } from '@reduxjs/toolkit';

// Auth state lives in memory only. The access token is NEVER persisted to
// localStorage/sessionStorage — it is hydrated from the login/refresh JSON body
// and kept in Redux state. The refresh token is an HttpOnly cookie the browser
// manages for us, so it is intentionally absent here.
const initialState = {
  // Short-lived JWT access token (memory only).
  accessToken: null,
  // 'initializing' until the first silent refresh resolves; then
  // 'authenticated' or 'unauthenticated'.
  status: 'initializing',
};

export const authSlice = createSlice({
  name: 'auth',
  initialState,
  reducers: {
    setAccessToken: (state, action) => {
      state.accessToken = action.payload || null;
      state.status = action.payload ? 'authenticated' : 'unauthenticated';
    },
    setAuthStatus: (state, action) => {
      state.status = action.payload;
    },
    clearAuth: (state) => {
      state.accessToken = null;
      state.status = 'unauthenticated';
    },
  },
});

export const { setAccessToken, setAuthStatus, clearAuth } = authSlice.actions;

export const selectAccessToken = (state) => state.auth.accessToken;
export const selectAuthStatus = (state) => state.auth.status;
export const selectIsAuthenticated = (state) => Boolean(state.auth.accessToken);

export default authSlice.reducer;
