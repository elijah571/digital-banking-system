import { randomUUID } from 'expo-crypto';
import * as SecureStore from 'expo-secure-store';

// A phone can lose its connection, or close the app, after the money was sent and before the answer came. So the key of a payment
// is saved on the phone before the first request. Until the bank says what happened to that key, the app offers no new payment.
const OPTIONS = { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY };
const place = (owner) => `elipay.payment.${String(owner).replace(/[^\w.-]/g, '_')}`;

export const NOT_SAVED_TEXT = 'Your phone could not save this payment safely, so it was not sent. Please try again.';

/** The payment that this customer sent from this phone and that has no answer yet, or null. */
export async function savedPayment(owner) {
  try {
    return JSON.parse((await SecureStore.getItemAsync(place(owner), OPTIONS)) || 'null');
  } catch {
    return null;
  }
}

export const forgetPayment = (owner) => SecureStore.deleteItemAsync(place(owner), OPTIONS).catch(() => {});

const unclear = (failure) => typeof failure?.status !== 'number' || failure.status >= 500 || failure.status === 409;

/**
 * Sends a payment that takes money out of the account. `about` is what the app shows about it later; the PIN is never saved.
 * An error without a clear answer from the bank has `unanswered`: the saved payment to ask about.
 */
export async function pay(owner, send, body, about) {
  const open = await savedPayment(owner);
  if (open) throw { unanswered: open };
  const payment = { ...about, key: randomUUID(), sentAt: new Date().toISOString() };
  try {
    await SecureStore.setItemAsync(place(owner), JSON.stringify(payment), OPTIONS);
  } catch {
    throw { data: { detail: NOT_SAVED_TEXT } };
  }
  try {
    const result = await send({ body, idempotencyKey: payment.key }).unwrap();
    await forgetPayment(owner);
    return result;
  } catch (failure) {
    if (unclear(failure)) throw { ...failure, unanswered: payment };
    await forgetPayment(owner);
    throw failure;
  }
}

// Opening a card deposit moves no money: the customer still has to pay it with the card. So its key only lives in memory.
let deposit = null;

export async function openDeposit(send, body) {
  const text = JSON.stringify(body);
  if (deposit?.text !== text) deposit = { text, key: randomUUID() };
  try {
    const result = await send({ body, idempotencyKey: deposit.key }).unwrap();
    deposit = null;
    return result;
  } catch (failure) {
    if (!unclear(failure)) deposit = null;
    throw failure;
  }
}
