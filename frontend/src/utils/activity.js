import { localTime } from './time';

const KINDS = {
  DEPOSIT_CREDIT: { title: 'Card deposit', type: 'DEPOSIT' },
  CARD_REVERSAL: { title: 'Card payment taken back', type: 'REFUND' },
  CARD_REVERSAL_RETURN: { title: 'Card payment returned', type: 'REFUND' },
  CARD_DEBT_PAID: { title: 'Paid for a returned card payment', type: 'ADJUSTMENT' },
  OUTBOUND_HOLD: { title: 'To another bank', type: 'WITHDRAWAL' },
  OUTBOUND_REVERSAL: { title: 'Returned by the bank', type: 'REFUND' },
  OPENING_BALANCE: { title: 'Opening deposit', type: 'DEPOSIT' },
  ADMIN_CREDIT: { title: 'Credit from Eli‑Pay', type: 'ADJUSTMENT' },
  ADMIN_DEDUCT: { title: 'Deduction by Eli‑Pay', type: 'ADJUSTMENT' },
};

const time = (value) => {
  const text = String(value || '');
  return Date.parse(/(Z|[+-]\d{2}:?\d{2})$/.test(text) ? text : `${text}Z`) || 0;
};

// One list, newest first: transfers between customers (transaction-service) and every other movement (the ledger).
// A transfer between two of the customer's own accounts is shown twice, once going out and once coming in.
export function buildHistory(transfers = [], movements = [], accountNumbers = []) {
  const own = new Set(accountNumbers);
  const rows = [];
  for (const tx of transfers) {
    const add = (sent) =>
      rows.push({
        key: `${tx.id}-${sent ? 'out' : 'in'}`,
        id: tx.id,
        title: tx.description || (sent ? `Transfer to ${tx.receiverAccountNumber}` : `Transfer from ${tx.senderAccountNumber}`),
        subtitle: localTime(tx.createdAt),
        type: sent ? 'TRANSFER' : 'RECEIVED',
        amount: sent ? -Number(tx.amount) : Number(tx.amount),
        status: tx.status,
        at: time(tx.createdAt),
      });
    if (own.has(tx.senderAccountNumber)) add(true);
    if (own.has(tx.receiverAccountNumber) && tx.status === 'COMPLETED') add(false);
  }
  for (const move of movements) {
    const kind = KINDS[move.type] || { title: 'Account entry', type: 'ENTRY' };
    rows.push({
      key: `entry-${move.entryId}-${move.accountNumber}`,
      id: `Entry ${move.entryId}`,
      title: kind.title,
      subtitle: localTime(move.createdAt),
      type: kind.type,
      amount: move.direction === 'IN' ? Number(move.amount) : -Number(move.amount),
      status: move.status,
      at: time(move.createdAt),
    });
  }
  return rows.sort((a, b) => b.at - a.at);
}
