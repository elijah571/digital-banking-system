import * as SecureStore from 'expo-secure-store';
import { forgetPayment, NOT_SAVED_TEXT, pay, savedPayment } from '../src/utils/payment';

const mockSafe = new Map();
jest.mock('expo-secure-store', () => ({
  WHEN_UNLOCKED_THIS_DEVICE_ONLY: 1,
  getItemAsync: jest.fn(async (key) => mockSafe.get(key) ?? null),
  setItemAsync: jest.fn(async (key, value) => { mockSafe.set(key, value); }),
  deleteItemAsync: jest.fn(async (key) => { mockSafe.delete(key); }),
}));

const body = { amount: '5000.00', receiverAccountNumber: '0123456789', pin: '1234' };
const about = { kind: 'transfer', amount: 5000, recipientName: 'Bola' };
const answers = (result) => jest.fn(() => ({ unwrap: async () => result }));
const fails = (failure) => jest.fn(() => ({ unwrap: async () => { throw failure; } }));

beforeEach(() => mockSafe.clear());

test('the key is on the phone before the request leaves, and without the PIN', async () => {
  let onPhone;
  const send = jest.fn(({ idempotencyKey }) => {
    onPhone = [...mockSafe.values()][0];
    expect(JSON.parse(onPhone).key).toBe(idempotencyKey);
    return { unwrap: async () => ({ id: 't1' }) };
  });
  await pay('ada', send, body, about);
  expect(onPhone).not.toContain('1234');
  expect(await savedPayment('ada')).toBeNull();
});

test('after a lost answer the payment is still there when the app opens again', async () => {
  const send = fails({ status: 'FETCH_ERROR' });
  await expect(pay('ada', send, body, about)).rejects.toMatchObject({ unanswered: { recipientName: 'Bola' } });
  let again;
  jest.isolateModules(() => { again = require('../src/utils/payment'); });
  expect((await again.savedPayment('ada')).key).toBe(send.mock.calls[0][0].idempotencyKey);
});

test('nothing new is sent while an older payment has no answer', async () => {
  await pay('ada', fails({ status: 502 }), body, about).catch(() => {});
  const second = answers({ id: 't2' });
  await expect(pay('ada', second, { ...body, amount: '9000.00' }, about)).rejects.toMatchObject({ unanswered: { amount: 5000 } });
  expect(second).not.toHaveBeenCalled();
});

test('a clear refusal ends the payment, and an unclear one does not', async () => {
  await pay('ada', fails({ status: 403 }), body, about).catch(() => {});
  expect(await savedPayment('ada')).toBeNull();
  for (const status of [409, 500, 503, 'FETCH_ERROR', 'PARSING_ERROR']) {
    await pay('ada', fails({ status }), body, about).catch(() => {});
    expect(await savedPayment('ada')).not.toBeNull();
    await forgetPayment('ada');
  }
});

test('a payment that cannot be saved is not sent', async () => {
  SecureStore.setItemAsync.mockRejectedValueOnce(new Error('full'));
  const send = answers({ id: 't1' });
  await expect(pay('ada', send, body, about)).rejects.toMatchObject({ data: { detail: NOT_SAVED_TEXT } });
  expect(send).not.toHaveBeenCalled();
});

test('the next person on this phone does not see it', async () => {
  await pay('ada', fails({ status: 502 }), body, about).catch(() => {});
  expect(await savedPayment('bola')).toBeNull();
});
