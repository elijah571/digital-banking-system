import { randomUUID } from 'expo-crypto';

// A phone can lose its connection after the money was sent and before the answer came. So the same payment keeps the same
// key until the bank gives a clear answer, and the bank never sends it twice.
let open = null;

export function paymentKey(body) {
  const { pin: _pin, ...payment } = body;
  const text = JSON.stringify(payment);
  if (open?.text !== text) open = { text, key: randomUUID() };
  return open.key;
}

const unclear = (failure) => typeof failure?.status !== 'number' || failure.status >= 500 || failure.status === 409;

/** Sends a payment. An error without a clear answer from the bank gets `unknown: true`. */
export async function pay(send, body) {
  try {
    const result = await send({ body, idempotencyKey: paymentKey(body) }).unwrap();
    open = null;
    return result;
  } catch (failure) {
    if (unclear(failure)) throw { ...failure, unknown: true };
    open = null;
    throw failure;
  }
}

export const UNKNOWN_TEXT =
  'We did not get an answer from the bank, so the money may be on its way. Check your transactions, or press the button again: it is never sent twice.';
