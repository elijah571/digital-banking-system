const escape = (value) => String(value ?? '—').replace(/[&<>"]/g, (sign) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[sign]);

// Prints only the receipt, not the page around it. In the print window the person can choose "Save as PDF".
export function printReceipt(amount, rows) {
  const button = document.activeElement;
  document.getElementById('receipt-frame')?.remove();
  const frame = document.createElement('iframe');
  frame.id = 'receipt-frame';
  frame.title = 'Receipt';
  frame.style.cssText = 'position:fixed;width:0;height:0;border:0;visibility:hidden';
  document.body.appendChild(frame);
  const page = frame.contentDocument;
  page.open();
  page.write(`<!doctype html><html lang="en"><head><title>Eli-Pay receipt</title><style>
    body{font:14px/1.5 system-ui,sans-serif;color:#1a1a1a;max-width:460px;margin:32px auto}
    h1{font-size:22px;margin:0} .sub{color:#666;margin:2px 0 24px} .amount{font-size:32px;font-weight:700;margin:0 0 20px}
    table{width:100%;border-collapse:collapse} td{padding:10px 0;border-top:1px solid #ddd;vertical-align:top}
    td:first-child{color:#666;padding-right:20px} td:last-child{text-align:right;font-weight:600;word-break:break-word}
    .foot{margin-top:24px;color:#666;font-size:12px}
    </style></head><body><h1>Eli‑Pay</h1><p class="sub">Transaction receipt</p><p class="amount">${escape(amount)}</p>
    <table>${rows.map(([name, value]) => `<tr><td>${escape(name)}</td><td>${escape(value)}</td></tr>`).join('')}</table>
    <p class="foot">Demo project: not a real bank, and no real money.</p></body></html>`);
  page.close();
  frame.contentWindow.focus();
  frame.contentWindow.print();
  // The keyboard goes back to the page, so Escape still closes the box.
  window.focus();
  button?.focus?.();
}
