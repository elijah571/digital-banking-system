import regularUrl from '../assets/fonts/noto-sans-regular.ttf?url';
import boldUrl from '../assets/fonts/noto-sans-bold.ttf?url';

const INK = [17, 24, 39];
const GREY = [100, 110, 125];
const LINE = [222, 226, 232];
const GOLD = [214, 169, 40];
const LEFT = 16;
const RIGHT = 194;
const BOTTOM = 278;
const DEMO_NOTE = 'Demo project: not a real bank, and no real money.';

// The fonts of a PDF have no naira sign, and not all letters of Yoruba names. So this small font goes into the file.
async function font(url) {
  const answer = await fetch(url);
  if (!answer.ok) throw new Error('The PDF could not be made. Please try again.');
  const bytes = new Uint8Array(await answer.arrayBuffer());
  let text = '';
  for (let i = 0; i < bytes.length; i += 0x8000) text += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(text);
}

/** The PDF code is big, so it loads only when somebody asks for a file. */
async function newPage(title) {
  const [{ jsPDF }, regular, bold] = await Promise.all([import('jspdf'), font(regularUrl), font(boldUrl)]);
  const pdf = new jsPDF({ unit: 'mm', format: 'a4', compress: true });
  pdf.addFileToVFS('regular.ttf', regular);
  pdf.addFont('regular.ttf', 'Noto', 'normal');
  pdf.addFileToVFS('bold.ttf', bold);
  pdf.addFont('bold.ttf', 'Noto', 'bold');
  pdf.setProperties({ title, author: 'Eli-Pay' });
  return pdf;
}

function write(pdf, text, x, y, { size = 9, bold = false, color = INK, align = 'left', width } = {}) {
  pdf.setFont('Noto', bold ? 'bold' : 'normal').setFontSize(size).setTextColor(...color);
  const lines = width ? pdf.splitTextToSize(String(text), width) : [String(text)];
  pdf.text(lines, x, y, { align, lineHeightFactor: 1.35 });
  return lines.length * size * 0.476;
}

function rule(pdf, y, color = LINE) {
  pdf.setDrawColor(...color).setLineWidth(0.2).line(LEFT, y, RIGHT, y);
}

function heading(pdf, title) {
  pdf.setFillColor(...GOLD).rect(LEFT, 14, 10, 1.6, 'F');
  write(pdf, 'Eli‑Pay'.replace('‑', '-'), LEFT, 24, { size: 17, bold: true });
  write(pdf, title, RIGHT, 24, { size: 11, color: GREY, align: 'right' });
}

/** @param amount  the text of the amount  @param rows  [name, value] pairs */
export async function receiptPdf(amount, rows) {
  const pdf = await newPage('Eli-Pay receipt');
  heading(pdf, 'Transaction receipt');
  write(pdf, amount, LEFT, 45, { size: 24, bold: true });
  let y = 56;
  for (const [name, value] of rows) {
    rule(pdf, y);
    write(pdf, name, LEFT, y + 7, { size: 10, color: GREY });
    const height = write(pdf, value ?? '—', RIGHT, y + 7, { size: 10, bold: true, align: 'right', width: 115 });
    y += Math.max(11, height + 6);
  }
  rule(pdf, y);
  write(pdf, `Made on ${new Date().toLocaleString()}. ${DEMO_NOTE}`, LEFT, y + 9, { size: 8, color: GREY });
  return pdf.output('blob');
}

const COLUMNS = [['Date', LEFT, 'left'], ['Description', 53, 'left'], ['Money in', 134, 'right'], ['Money out', 164, 'right'], ['Balance', RIGHT, 'right']];

/** @param facts  [name, value] pairs above the table  @param rows  arrays of date, description, reference, money in, money out, balance */
export async function statementPdf(facts, rows) {
  const pdf = await newPage('Eli-Pay account statement');
  heading(pdf, 'Account statement');
  facts.forEach(([name, value], index) => {
    const x = index % 2 ? 108 : LEFT;
    const y = 36 + Math.floor(index / 2) * 12;
    write(pdf, name, x, y, { size: 8, color: GREY });
    write(pdf, pdf.splitTextToSize(String(value), 84)[0], x, y + 5, { size: 10, bold: true });
  });
  let y = 41 + Math.ceil(facts.length / 2) * 12;
  const tableHead = () => {
    pdf.setFillColor(245, 246, 248).rect(LEFT - 2, y - 5, RIGHT - LEFT + 4, 8, 'F');
    COLUMNS.forEach(([name, x, align]) => write(pdf, name, x, y, { size: 8, bold: true, color: GREY, align }));
    y += 9;
  };
  tableHead();
  for (const [date, description, reference, moneyIn, moneyOut, balance] of rows) {
    pdf.setFont('Noto', 'normal').setFontSize(7);
    const small = pdf.splitTextToSize(String(reference || ''), 56);
    const height = 8 + small.length * 3.4;
    if (y + height > BOTTOM) {
      pdf.addPage();
      y = 22;
      tableHead();
    }
    write(pdf, date, LEFT, y, { size: 8, width: 34 });
    write(pdf, description, 53, y, { size: 8.5, bold: true });
    small.forEach((line, index) => write(pdf, line, 53, y + 4 + index * 3.4, { size: 7, color: GREY }));
    write(pdf, moneyIn, 134, y, { size: 8, align: 'right' });
    write(pdf, moneyOut, 164, y, { size: 8, align: 'right' });
    write(pdf, balance, RIGHT, y, { size: 8, bold: true, align: 'right' });
    rule(pdf, y + height - 5);
    y += height;
  }
  if (!rows.length) write(pdf, 'Nothing happened on this account yet.', LEFT, y, { color: GREY });
  const pages = pdf.getNumberOfPages();
  for (let page = 1; page <= pages; page += 1) {
    pdf.setPage(page);
    write(pdf, DEMO_NOTE, LEFT, 289, { size: 7.5, color: GREY });
    write(pdf, `Page ${page} of ${pages}`, RIGHT, 289, { size: 7.5, color: GREY, align: 'right' });
  }
  return pdf.output('blob');
}
