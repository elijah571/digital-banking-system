// Read a readable (non-HttpOnly) cookie by name. Used for the CSRF
// double-submit token (XSRF-TOKEN) that the backend sets as a readable cookie.
export function readCookie(name) {
  if (typeof document === 'undefined' || !document.cookie) return null;
  const match = document.cookie
    .split('; ')
    .find((row) => row.startsWith(`${name}=`));
  return match ? decodeURIComponent(match.slice(name.length + 1)) : null;
}

export function readCsrfToken() {
  return readCookie('XSRF-TOKEN');
}
