import { money } from '../data';
import { localTime } from './time';

const NAMES = {
  OPENING_BALANCE: 'Opening deposit',
  DEPOSIT_CREDIT: 'Card deposit',
  CARD_REVERSAL: 'Card payment taken back',
  CARD_REVERSAL_RETURN: 'Card payment returned',
  CARD_DEBT_PAID: 'Paid for a returned card payment',
  TRANSFER_HOLD: 'Transfer sent',
  TRANSFER_SETTLE: 'Transfer received',
  TRANSFER_RELEASE: 'Transfer returned',
  OUTBOUND_HOLD: 'To another bank',
  OUTBOUND_RELEASE: 'Bank transfer returned',
  OUTBOUND_REVERSAL: 'Returned by the bank',
  ADMIN_CREDIT: 'Credit from Eli-Pay',
  ADMIN_DEDUCT: 'Deduction by Eli-Pay',
};

// A spreadsheet runs a cell that starts with one of these signs as a formula, so it gets a quote mark in front. Money is safe.
const safe = (value) => {
  const text = String(value ?? '');
  return /^[=+\-@\t\r]/.test(text) && !/^-?\d+(\.\d+)?$/.test(text) ? `'${text}` : text;
};

// Added in kobo, because a sum of decimals such as 0.1 is not exact.
const total = (lines, direction) => lines.filter((line) => line.direction === direction)
  .reduce((sum, line) => sum + Math.round(Number(line.amount) * 100), 0) / 100;
const isIn = (line) => line.direction === 'CREDIT';

export function statementCsv(lines) {
  const rows = lines.map((line) => [
    localTime(line.createdAt),
    NAMES[line.entryType] || line.entryType,
    line.reference,
    isIn(line) ? line.amount : '',
    isIn(line) ? '' : line.amount,
    line.runningBalance,
  ]);
  const text = [['Date', 'Description', 'Reference', 'Money in', 'Money out', 'Balance'], ...rows]
    .map((row) => row.map((cell) => `"${safe(cell).replaceAll('"', '""')}"`).join(','))
    .join('\n');
  // The first sign tells Excel that the file is UTF-8.
  return new Blob([`\uFEFF${text}`], { type: 'text/csv;charset=utf-8' });
}

/** What the PDF shows above and in its table. */
export function statementParts(lines, { accountNumber, customerName }) {
  const day = (line) => localTime(line?.createdAt).split(',')[0];
  return {
    facts: [
      ['Account holder', customerName || 'Customer'],
      ['Account number', accountNumber],
      ['Period', lines.length ? `${day(lines[0])} to ${day(lines.at(-1))}` : '—'],
      ['Balance at the end', money(lines.at(-1)?.runningBalance || 0)],
      ['Money in', money(total(lines, 'CREDIT'))],
      ['Money out', money(total(lines, 'DEBIT'))],
    ],
    rows: lines.map((line) => [
      localTime(line.createdAt),
      NAMES[line.entryType] || line.entryType,
      line.reference,
      isIn(line) ? money(line.amount) : '',
      isIn(line) ? '' : money(line.amount),
      money(line.runningBalance),
    ]),
  };
}

export function saveFile(name, blob) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 10000);
}
