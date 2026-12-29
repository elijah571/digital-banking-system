import { File, Paths } from 'expo-file-system';
import * as Sharing from 'expo-sharing';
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

/** Makes the file and opens the phone's share menu. The copy in the app is deleted afterwards. */
export async function shareStatement(lines, accountNumber) {
  const file = new File(Paths.cache, `statement-${accountNumber}.csv`);
  file.create({ overwrite: true });
  try {
    file.write(`\uFEFF${statementCsv(lines)}`);
    await Sharing.shareAsync(file.uri, { mimeType: 'text/csv', UTI: 'public.comma-separated-values-text', dialogTitle: 'Share your statement' });
  } finally {
    if (file.exists) file.delete();
  }
}
