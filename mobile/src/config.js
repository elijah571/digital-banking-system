// Expo puts these values into the app when it is built, so everybody can read them. Never add a secret here.
const url = process.env.EXPO_PUBLIC_API_URL || 'https://elipay-demo.duckdns.org';

export const API_URL = url.replace(/\/+$/, '');
export const DEMO = process.env.EXPO_PUBLIC_DEMO !== 'false';
// The logins that everybody shares have made-up emails, so their messages are shown in the app. A visitor gets real emails.
export const isSharedLogin = (email) => DEMO && /@demo\.elipay\.example$/i.test(email || '');
export const STRIPE_KEY = process.env.EXPO_PUBLIC_STRIPE_PUBLISHABLE_KEY || '';
export const WEBSITE_URL = DEMO ? API_URL : process.env.EXPO_PUBLIC_WEBSITE_URL || API_URL;
export const CODE_URL = 'https://github.com/elijah571/digital-banking-system';

// The simulated bank account that always has the customer's own name (DEMO_OWN_ACCOUNT in compose.demo.yaml).
export const DEMO_OWN_ACCOUNT = { bankCode: '001', bank: 'Simulated Bank Alpha', accountNumber: '0123456785' };
