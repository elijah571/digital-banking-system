// A page can lose its connection, or be closed, after the money was sent and before the answer came. So the key of a payment is
// saved in the browser before the first request. Until the bank says what happened to that key, no new payment is offered.
const place = (owner) => `elipay.payment.${owner}`;
// Only for a browser that refuses to save. Then the key still survives a lost connection, but not a reload.
const memory = new Map();

export function savedPayment(owner) {
  try {
    return JSON.parse(localStorage.getItem(place(owner)) || 'null') || memory.get(owner) || null;
  } catch {
    return memory.get(owner) || null;
  }
}

export function forgetPayment(owner) {
  memory.delete(owner);
  try {
    localStorage.removeItem(place(owner));
  } catch {
    // Nothing was saved.
  }
}

const unclear = (failure) => typeof failure?.status !== 'number' || failure.status >= 500 || failure.status === 409;

/**
 * Sends a payment that takes money out of the account. `about` is what the page shows about it later; the PIN is never saved.
 * An error without a clear answer from the bank has `unanswered`: the saved payment to ask about.
 */
export async function pay(owner, send, body, about) {
  const open = savedPayment(owner);
  if (open) throw { unanswered: open };
  const payment = { ...about, key: crypto.randomUUID(), sentAt: new Date().toISOString() };
  memory.set(owner, payment);
  try {
    localStorage.setItem(place(owner), JSON.stringify(payment));
  } catch {
    // The copy in memory is used.
  }
  try {
    const result = await send({ body, idempotencyKey: payment.key }).unwrap();
    forgetPayment(owner);
    return result;
  } catch (failure) {
    if (unclear(failure)) throw { ...failure, unanswered: payment };
    forgetPayment(owner);
    throw failure;
  }
}
