import * as SecureStore from 'expo-secure-store';
import { NetworkError, readCookie, refreshSession, signIn, signOut } from '../src/session';

const mockSafe = new Map();
jest.mock('expo-secure-store', () => ({
  WHEN_UNLOCKED_THIS_DEVICE_ONLY: 1,
  getItemAsync: jest.fn(async (key) => mockSafe.get(key) ?? null),
  setItemAsync: jest.fn(async (key, value) => { mockSafe.set(key, value); }),
  deleteItemAsync: jest.fn(async (key) => { mockSafe.delete(key); }),
}));

const cookies = (refresh, csrf) =>
  `refresh_token=${refresh}; Path=/api/v1/auth; Max-Age=604800; Expires=Sun, 03 Jan 2027 19:56:50 GMT; Secure; HttpOnly, XSRF-TOKEN=${csrf}; Path=/; Secure`;
const answer = (status, body, header) => ({
  ok: status < 400, status, text: async () => (body ? JSON.stringify(body) : ''), headers: { get: (name) => (name === 'set-cookie' ? header : null) },
});

beforeEach(() => {
  mockSafe.clear();
  global.fetch = jest.fn();
});

const login = async () => {
  fetch.mockResolvedValueOnce(answer(200, { accessToken: 'a1' }, cookies('r1', 'c1')));
  await signIn('ada@demo.elipay.example', 'secret');
};

test('reads one cookie out of a joined header with a date in it', () => {
  expect(readCookie(cookies('abc', 'xyz'), 'refresh_token')).toBe('abc');
  expect(readCookie(cookies('abc', 'xyz'), 'XSRF-TOKEN')).toBe('xyz');
  expect(readCookie('refresh_token=; Max-Age=0', 'refresh_token')).toBeNull();
  expect(readCookie(null, 'refresh_token')).toBeNull();
});

test('keeps the login only in secure storage, and never the password', async () => {
  await login();
  expect([...mockSafe.values()]).toEqual([JSON.stringify({ refresh: 'r1', csrf: 'c1' })]);
  expect(SecureStore.setItemAsync).toHaveBeenLastCalledWith(expect.anything(), expect.anything(), { keychainAccessible: 1 });
  expect(fetch.mock.calls[0][1].credentials).toBe('omit');
});

test('a refused login saves nothing and shows the reason from the bank', async () => {
  fetch.mockResolvedValueOnce(answer(401, { detail: 'Invalid email or password' }));
  await expect(signIn('ada@demo.elipay.example', 'wrong')).rejects.toThrow('Invalid email or password');
  expect(mockSafe.size).toBe(0);
});

test('renews with the saved cookies, and keeps the new refresh token', async () => {
  await login();
  fetch.mockResolvedValueOnce(answer(200, { accessToken: 'a2' }, cookies('r2', 'c2')));
  await expect(refreshSession()).resolves.toBe('a2');
  expect(fetch.mock.calls[1][1].headers).toEqual({ Cookie: 'refresh_token=r1; XSRF-TOKEN=c1', 'X-XSRF-TOKEN': 'c1' });
  expect(JSON.parse([...mockSafe.values()][0])).toEqual({ refresh: 'r2', csrf: 'c2' });
});

test('many renewals at the same moment send one request', async () => {
  await login();
  fetch.mockResolvedValue(answer(200, { accessToken: 'a2' }, cookies('r2', 'c2')));
  await expect(Promise.all([refreshSession(), refreshSession(), refreshSession()])).resolves.toEqual(['a2', 'a2', 'a2']);
  expect(fetch).toHaveBeenCalledTimes(2);
});

test('a refused renewal ends the login', async () => {
  await login();
  fetch.mockResolvedValueOnce(answer(401, { detail: 'expired' }));
  await expect(refreshSession()).resolves.toBeNull();
  expect(mockSafe.size).toBe(0);
});

test.each([['no internet', () => Promise.reject(new TypeError('Network request failed'))], ['a busy bank', () => Promise.resolve(answer(503))]])(
  '%s does not end the login', async (_name, reply) => {
    await login();
    fetch.mockImplementationOnce(reply);
    await expect(refreshSession()).rejects.toBeInstanceOf(NetworkError);
    expect(mockSafe.size).toBe(1);
  });

test('signing out empties the storage even without internet', async () => {
  await login();
  fetch.mockRejectedValueOnce(new TypeError('Network request failed'));
  await signOut();
  expect(mockSafe.size).toBe(0);
});
