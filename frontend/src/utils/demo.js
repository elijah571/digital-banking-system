// The public demo is built with VITE_DEMO=true (compose.demo.yaml). A normal build has none of this on.
export const DEMO = import.meta.env.VITE_DEMO === 'true';
export const DEMO_PASSWORD = import.meta.env.VITE_DEMO_PASSWORD || '';
export const DEMO_PIN = '1234';

export const DEMO_USERS = [
  { name: 'Customer', email: 'ada@demo.elipay.example', about: 'Send money, pay a bank, freeze the account' },
  { name: 'Risk analyst', email: 'risk@demo.elipay.example', about: 'Review a stopped transfer' },
  { name: 'Compliance', email: 'compliance@demo.elipay.example', about: 'Approve an unblock request' },
  { name: 'Treasury', email: 'treasury@demo.elipay.example', about: 'Approve a large payout' },
  { name: 'Finance', email: 'finance@demo.elipay.example', about: 'Check that the ledger balances' },
  { name: 'Support', email: 'support@demo.elipay.example', about: 'Look up a customer' },
  { name: 'Auditor', email: 'auditor@demo.elipay.example', about: 'See everything, change nothing' },
];
