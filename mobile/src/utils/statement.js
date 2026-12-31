import { Directory, File, Paths } from 'expo-file-system';
import * as Print from 'expo-print';
import * as Sharing from 'expo-sharing';
import { DEMO } from '../config';
import { money } from './money';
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

const escape = (value) => String(value ?? '—').replace(/[&<>"']/g, (sign) => `&#${sign.charCodeAt(0)};`);
const NOTE = 'Demo project: not a real bank, and no real money.';
const STYLE = `<meta charset="utf-8"><style>
  @page{margin:14mm} *{box-sizing:border-box;-webkit-print-color-adjust:exact;print-color-adjust:exact} body{font:12px/1.45 Roboto,-apple-system,sans-serif;color:#111827;margin:0}
  .mark{width:36px;height:5px;background:#d6a928} .head{display:flex;justify-content:space-between;align-items:baseline;margin:10px 0 22px}
  h1{font-size:24px;margin:0} .grey{color:#646e7d} .amount{font-size:32px;font-weight:700;margin:0 0 16px}
  table{width:100%;border-collapse:collapse} td,th{padding:8px 4px;border-bottom:1px solid #dee2e8;vertical-align:top;text-align:left}
  .r{text-align:right;white-space:nowrap} .receipt td:last-child{text-align:right;font-weight:700;word-break:break-word}
  .facts{display:flex;flex-wrap:wrap;margin-bottom:16px} .facts div{width:50%;margin-bottom:10px} .facts b{display:block;font-size:13px}
  .lines{font-size:10.5px} .lines th{background:#f5f6f8;color:#646e7d;font-size:10px} tr{page-break-inside:avoid} thead{display:table-header-group}
  .small{font-size:9px;word-break:break-all} .foot{margin-top:18px;font-size:10px}</style>`;
const page = (title, body) => `<!doctype html><html lang="en"><head>${STYLE}</head><body><div class="mark"></div>
  <div class="head"><h1>Eli-Pay</h1><span class="grey">${title}</span></div>${body}
  <p class="foot grey">Made on ${escape(new Date().toLocaleString())}.${DEMO ? ` ${NOTE}` : ''}</p></body></html>`;

export const receiptHtml = (amount, rows) => page('Transaction receipt', `<p class="amount">${escape(amount)}</p><table class="receipt">
  ${rows.map(([name, value]) => `<tr><td class="grey">${escape(name)}</td><td>${escape(value)}</td></tr>`).join('')}</table>`);

// Added in kobo, because a sum of decimals such as 0.1 is not exact.
const total = (lines, direction) => lines.filter((line) => line.direction === direction)
  .reduce((sum, line) => sum + Math.round(Number(line.amount) * 100), 0) / 100;

export function statementHtml(lines, { accountNumber, customerName }) {
  const day = (line) => localTime(line?.createdAt).split(',')[0];
  const facts = [
    ['Account holder', customerName || 'Customer'], ['Account number', accountNumber],
    ['Period', `${day(lines[0])} to ${day(lines.at(-1))}`], ['Balance at the end', money(lines.at(-1)?.runningBalance || 0)],
    ['Money in', money(total(lines, 'CREDIT'))], ['Money out', money(total(lines, 'DEBIT'))],
  ];
  const cell = (show, amount) => `<td class="r">${show ? escape(money(amount)) : ''}</td>`;
  return page('Account statement', `<div class="facts">${facts.map(([name, value]) => `<div><span class="grey">${name}</span><b>${escape(value)}</b></div>`).join('')}</div>
    <table class="lines"><thead><tr><th>Date</th><th>Description</th><th class="r">Money in</th><th class="r">Money out</th><th class="r">Balance</th></tr></thead><tbody>
    ${lines.map((line) => `<tr><td>${escape(localTime(line.createdAt))}</td><td><b>${escape(NAMES[line.entryType] || line.entryType)}</b><div class="small grey">${escape(line.reference)}</div></td>
      ${cell(line.direction === 'CREDIT', line.amount)}${cell(line.direction !== 'CREDIT', line.amount)}<td class="r"><b>${escape(money(line.runningBalance))}</b></td></tr>`).join('')}
    </tbody></table>`);
}

const FOLDER = 'shared';

/** Deletes the files that were made for sharing. */
export function forgetFiles() {
  try {
    const folder = new Directory(Paths.cache, FOLDER);
    if (folder.exists) folder.delete();
  } catch {
    // They are in the cache of the app, so the phone deletes them later.
  }
}

/** A new file for the share menu. It stays until the next one, because an email app reads it only when the email is sent. */
function newFile(name) {
  forgetFiles();
  const folder = new Directory(Paths.cache, FOLDER);
  folder.create({ intermediates: true, idempotent: true });
  return new File(folder, name);
}

async function sharePdf(html, name, dialogTitle) {
  const made = new File((await Print.printToFileAsync({ html })).uri);
  // The phone gives the file a random name, and the person sees the name.
  const file = newFile(name);
  await made.move(file);
  await Sharing.shareAsync(file.uri, { mimeType: 'application/pdf', UTI: 'com.adobe.pdf', dialogTitle });
}

export const shareReceiptPdf = (amount, rows, reference) =>
  sharePdf(receiptHtml(amount, rows), `elipay-receipt-${String(reference || 'payment').replace(/[^A-Za-z0-9-]+/g, '-')}.pdf`, 'Share your receipt');

/** @param format  pdf or csv */
export async function shareStatement(lines, { accountNumber, customerName, format }) {
  const name = `elipay-statement-${accountNumber}.${format}`;
  if (format === 'pdf') return sharePdf(statementHtml(lines, { accountNumber, customerName }), name, 'Share your statement');
  const file = newFile(name);
  file.create();
  file.write(`\uFEFF${statementCsv(lines)}`);
  return Sharing.shareAsync(file.uri, { mimeType: 'text/csv', UTI: 'public.comma-separated-values-text', dialogTitle: 'Share your statement' });
}
