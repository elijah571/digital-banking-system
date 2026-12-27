// Money handling helpers.
//
// Floating-point arithmetic is unsafe for money (e.g. 0.1 + 0.2 !== 0.3), so we
// represent and compare amounts in integer MINOR UNITS (kobo for NGN) wherever
// we do arithmetic or comparisons. Display/formatting still uses Intl via
// `money()` below and is unaffected.
//
// The BACKEND is the source of truth for balances and limits. Any client-side
// balance check here is a UX hint only — never authoritative.

const MINOR_UNITS_PER_MAJOR = 100; // NGN -> kobo

// Convert a user-entered / major-unit value (string or number) to integer minor units.
// Returns NaN for invalid input.
export function toMinorUnits(value) {
  if (value === null || value === undefined || value === '') return NaN;
  const str = String(value).trim().replace(/[₦,\s]/g, '');
  if (!/^-?\d*(\.\d*)?$/.test(str) || str === '' || str === '-' || str === '.') return NaN;
  const negative = str.startsWith('-');
  const [whole, fraction = ''] = str.replace('-', '').split('.');
  // Round to 2 decimal places of minor units to avoid float drift.
  const fracPadded = (fraction + '00').slice(0, 2);
  const minor = Number(whole || '0') * MINOR_UNITS_PER_MAJOR + Number(fracPadded || '0');
  if (!Number.isFinite(minor)) return NaN;
  return negative ? -minor : minor;
}

// Convert integer minor units back to a major-unit Number (for display helpers
// that still expect a major-unit value).
export function toMajorUnits(minor) {
  if (!Number.isFinite(minor)) return 0;
  return minor / MINOR_UNITS_PER_MAJOR;
}

// Canonical fixed-decimal string (e.g. "1500.00") for sending to the backend.
// Keeps deposit/withdrawal/transfer amount formatting consistent.
export function toAmountString(value) {
  const minor = toMinorUnits(value);
  if (!Number.isFinite(minor)) return '0.00';
  return toMajorUnits(minor).toFixed(2);
}

// Is the entered amount a valid, positive monetary value?
export function isValidAmount(value) {
  const minor = toMinorUnits(value);
  return Number.isFinite(minor) && minor > 0;
}

// UX-only check: does `amount` exceed `balance` (both major units)?
// Decimal-safe via minor-unit comparison. Backend remains authoritative.
export function exceedsBalance(amount, balance) {
  const amountMinor = toMinorUnits(amount);
  const balanceMinor = toMinorUnits(balance);
  if (!Number.isFinite(amountMinor) || !Number.isFinite(balanceMinor)) return false;
  return amountMinor > balanceMinor;
}

// ₦1,234.50. Written by hand, because phones do not all know the naira sign.
export function money(value) {
  const amount = Number(value) || 0;
  const [whole, kobo] = Math.abs(amount).toFixed(2).split('.');
  return `${amount < 0 ? '-' : ''}₦${whole.replace(/\B(?=(\d{3})+$)/g, ',')}.${kobo}`;
}
