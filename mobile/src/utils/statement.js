import { File, Paths } from 'expo-file-system';
import * as Sharing from 'expo-sharing';

const HEAD = ['Line ID', 'Entry type', 'Reference', 'Direction', 'Amount', 'Running balance'];

// A spreadsheet runs a cell that starts with one of these signs as a formula, so it gets a quote mark in front. Money is safe.
const safe = (value) => {
  const text = String(value ?? '');
  return /^[=+\-@\t\r]/.test(text) && !/^-?\d+(\.\d+)?$/.test(text) ? `'${text}` : text;
};

export function statementCsv({ content }) {
  const rows = content.map((line) => [line.lineId, line.entryType, line.reference, line.direction, line.amount, line.runningBalance]);
  return [HEAD, ...rows].map((row) => row.map((cell) => `"${safe(cell).replaceAll('"', '""')}"`).join(',')).join('\n');
}

/** Makes the file and opens the phone's share menu. The copy in the app is deleted afterwards. */
export async function shareStatement(statement, accountNumber) {
  const file = new File(Paths.cache, `statement-${accountNumber}.csv`);
  file.create({ overwrite: true });
  try {
    file.write(statementCsv(statement));
    await Sharing.shareAsync(file.uri, { mimeType: 'text/csv', UTI: 'public.comma-separated-values-text', dialogTitle: 'Share your statement' });
  } finally {
    if (file.exists) file.delete();
  }
}
