import { localTime } from './time';

const NAMES = {
  OPENING_BALANCE: 'Opening deposit',
  DEPOSIT_CREDIT: 'Card deposit',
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

export function statementCsv(lines) {
  const rows = lines.map((line) => [
    localTime(line.createdAt),
    NAMES[line.entryType] || line.entryType,
    line.reference,
    line.direction === 'CREDIT' ? line.amount : '',
    line.direction === 'CREDIT' ? '' : line.amount,
    line.runningBalance,
  ]);
  return [['Date', 'Description', 'Reference', 'Money in', 'Money out', 'Balance'], ...rows]
    .map((row) => row.map((cell) => `"${safe(cell).replaceAll('"', '""')}"`).join(','))
    .join('\n');
}

export function saveFile(name, text) {
  // The first sign tells Excel that the file is UTF-8.
  const url = URL.createObjectURL(new Blob([`\uFEFF${text}`], { type: 'text/csv;charset=utf-8' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = name;
  link.click();
  URL.revokeObjectURL(url);
}
