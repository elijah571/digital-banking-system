import * as SecureStore from 'expo-secure-store';
import { API_URL } from './config';

// The website keeps its login in cookies that the browser looks after. A phone app has no browser, so the app does that part:
// - the refresh token and the CSRF token are kept in the phone's secure storage (Keychain or Keystore);
// - they are sent only to renew the login or to sign out. Every other request carries only the short access token, in memory.
const KEY = 'elipay.session';
const OPTIONS = { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY };
const TIMEOUT_MS = 30000;

export class NetworkError extends Error {}

export async function request(path, { timeout = TIMEOUT_MS, ...options } = {}) {
  const stop = new AbortController();
  const timer = setTimeout(() => stop.abort(), timeout);
  try {
    // 'omit': the phone must not keep or add cookies by itself.
    const response = await fetch(`${API_URL}${path}`, { ...options, credentials: 'omit', signal: stop.signal });
    const text = await response.text();
    let body = null;
    if (text) {
      try {
        body = JSON.parse(text);
      } catch {
        body = { detail: text.length < 200 && !text.startsWith('<') ? text : undefined };
      }
    }
    return { ok: response.ok, status: response.status, body, cookies: response.headers.get('set-cookie') };
  } catch {
    throw new NetworkError('Unable to reach the banking service. Check your connection and try again.');
  } finally {
    clearTimeout(timer);
  }
}

export function readCookie(header, name) {
  return header?.match(new RegExp(`(?:^|[,;\\s])${name}=([^;,\\s]+)`))?.[1] || null;
}

async function save(cookies) {
  const refresh = readCookie(cookies, 'refresh_token');
  const csrf = readCookie(cookies, 'XSRF-TOKEN');
  if (refresh && csrf) await SecureStore.setItemAsync(KEY, JSON.stringify({ refresh, csrf }), OPTIONS);
}

async function saved() {
  try {
    return JSON.parse((await SecureStore.getItemAsync(KEY, OPTIONS)) || 'null');
  } catch {
    return null;
  }
}

const forget = () => SecureStore.deleteItemAsync(KEY, OPTIONS).catch(() => {});

const withCookies = ({ refresh, csrf }) => ({
  method: 'POST',
  headers: { Cookie: `refresh_token=${refresh}; XSRF-TOKEN=${csrf}`, 'X-XSRF-TOKEN': decodeURIComponent(csrf) },
});

export async function signIn(email, password) {
  const answer = await request('/api/v1/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ email, password }),
  });
  if (!answer.ok) throw Object.assign(new Error(answer.body?.detail || 'Your email or password is not correct.'), { status: answer.status });
  await save(answer.cookies);
  return answer.body;
}

// Gives a new access token, or null when the login is over. Throws NetworkError when the bank cannot be reached, and then the
// saved login is kept. Calls at the same moment share one request, because a refresh token works only once.
let refreshing = null;
export function refreshSession() {
  refreshing ??= (async () => {
    const session = await saved();
    if (!session) return null;
    const answer = await request('/api/v1/auth/refresh', withCookies(session));
    if (answer.ok && answer.body?.accessToken) {
      await save(answer.cookies);
      return answer.body.accessToken;
    }
    if (answer.status >= 500 || answer.status === 429) throw new NetworkError('The bank is busy. Please try again.');
    await forget();
    return null;
  })().finally(() => {
    refreshing = null;
  });
  return refreshing;
}

export async function signOut() {
  const session = await saved();
  await forget();
  if (session) await request('/api/v1/auth/logout', { ...withCookies(session), timeout: 8000 }).catch(() => {});
}
