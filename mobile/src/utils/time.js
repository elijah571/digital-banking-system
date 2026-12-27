// The backend sends some times without a zone. They are UTC, so say so before showing them in the user's own time.
export function localTime(value) {
  if (!value) return '—';
  const text = String(value);
  const date = new Date(/(Z|[+-]\d{2}:?\d{2})$/.test(text) ? text : `${text}Z`);
  return Number.isNaN(date.getTime()) ? '—' : date.toLocaleString();
}

export function greeting(hour = new Date().getHours()) {
  if (hour < 12) return 'Good morning';
  return hour < 17 ? 'Good afternoon' : 'Good evening';
}
