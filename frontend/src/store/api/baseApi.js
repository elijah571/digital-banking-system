import { createApi, fetchBaseQuery } from '@reduxjs/toolkit/query/react';
import { Mutex } from 'async-mutex';
import { readCsrfToken } from '../../utils/cookies';
import { DEMO } from '../../utils/demo';
import { setAccessToken, clearAuth } from '../slices/authSlice';

// The demo serves the website and the API from one address.
const gatewayUrl = DEMO ? window.location.origin : import.meta.env.VITE_API_URL || 'http://localhost:8080';

const MUTATION_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

const isPublicAuthRequest = (args) => {
  const url = typeof args === 'string' ? args : args?.url || '';
  return /^\/?api\/v1\/auth\/(register|verify-email|resend-verification|login|refresh|logout|forgot-password|reset-password)(?:[/?]|$)/.test(url);
};

const rawBaseQuery = fetchBaseQuery({
  baseUrl: gatewayUrl,
  // Send cookies (refresh_token HttpOnly + XSRF-TOKEN) on every request.
  credentials: 'include',
  prepareHeaders: (headers, { endpoint, getState, type }) => {
    const skipAuth = headers.has('x-skip-auth');
    headers.delete('x-skip-auth');
    const publicAuthEndpoints = [
      'login', 'register', 'verifyEmail', 'resendVerification', 'refreshToken',
      'logout', 'forgotPassword', 'resetPassword',
    ];
    // Access token is kept in memory (Redux auth slice) — never localStorage.
    const token = skipAuth || publicAuthEndpoints.includes(endpoint)
      ? null
      : getState()?.auth?.accessToken;
    if (token) headers.set('authorization', `Bearer ${token}`);

    // CSRF double-submit: for state-changing requests, echo the readable
    // XSRF-TOKEN cookie back as a header.
    if (type === 'mutation') {
      const csrf = readCsrfToken();
      if (csrf) headers.set('x-xsrf-token', csrf);
    }

    if (!headers.has('x-request-id')) headers.set('x-request-id', crypto.randomUUID());
    return headers;
  },
});

// Asks for a new access token with the HttpOnly refresh cookie, and gives null when there is no session. The gateway refuses this
// call without the CSRF header. Calls at the same moment share one request, because a refresh token works only once.
let refreshInFlight = null;
export function refreshSession() {
  refreshInFlight ??= (async () => {
    const csrf = readCsrfToken();
    const response = await fetch(`${gatewayUrl}/api/v1/auth/refresh`, {
      method: 'POST',
      credentials: 'include',
      headers: { 'x-request-id': crypto.randomUUID(), ...(csrf ? { 'x-xsrf-token': csrf } : {}) },
    });
    return response.ok ? (await response.json())?.accessToken || null : null;
  })()
    .catch(() => null)
    .finally(() => { refreshInFlight = null; });
  return refreshInFlight;
}

// Single-flight refresh: multiple concurrent 401s must trigger exactly ONE
// /auth/refresh call. All other requests wait on this mutex, then retry.
const refreshMutex = new Mutex();

const baseQueryWithReauth = async (args, api, extraOptions) => {
  // If a refresh is already in flight, wait for it before firing the request so
  // we don't stampede the refresh endpoint.
  await refreshMutex.waitForUnlock();

  let result = await rawBaseQuery(args, api, extraOptions);

  if (result.error?.status === 401 && !isPublicAuthRequest(args)) {
    if (!refreshMutex.isLocked()) {
      // We are the first 401 — acquire the lock and perform the single refresh.
      const release = await refreshMutex.acquire();
      try {
        const accessToken = await refreshSession();
        if (accessToken) {
          // Store the new access token in memory and retry the original request.
          api.dispatch(setAccessToken(accessToken));
          result = await rawBaseQuery(args, api, extraOptions);
        } else {
          // Refresh failed — clear in-memory auth; UI will route to login.
          api.dispatch(clearAuth());
        }
      } finally {
        release();
      }
    } else {
      // A refresh is already running — wait for it, then retry once.
      await refreshMutex.waitForUnlock();
      result = await rawBaseQuery(args, api, extraOptions);
    }
  }

  return result;
};

export const baseApi = createApi({
  reducerPath: 'bankingApi',
  baseQuery: baseQueryWithReauth,
  tagTypes: [
    'User',
    'Account',
    'Transaction',
    'Deposit',
    'Withdrawal',
    'Payout',
    'Merchant',
    'Banks',
    'Beneficiary',
    'Audit',
    'Reconciliation',
    'KycReview',
    'Adjustment',
    'AccessRequest',
    'UnblockRequest',
    'RiskAlert',
    'Notification',
    'Ticket',
  ],
  endpoints: () => ({}),
});
