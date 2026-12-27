// The public demo is built with VITE_DEMO=true (compose.demo.yaml). A normal build has none of this on.
export const DEMO = import.meta.env.VITE_DEMO === 'true';

// The logins that everybody shares have made-up emails, so their messages are shown on the page. A visitor gets real emails.
export const isSharedLogin = (email) => DEMO && /@demo\.elipay\.example$/i.test(email || '');

// The simulated bank account that always has the customer's own name (DEMO_OWN_ACCOUNT in compose.demo.yaml).
export const DEMO_OWN_ACCOUNT = { bankCode: '001', bank: 'Simulated Bank Alpha', accountNumber: '0123456785' };
