// Expo puts these values into the app when it is built, so everybody can read them. Never add a secret here.
const url = process.env.EXPO_PUBLIC_API_URL || 'https://elipay-demo.duckdns.org';

export const API_URL = url.replace(/\/+$/, '');
export const DEMO = process.env.EXPO_PUBLIC_DEMO !== 'false';
export const STRIPE_KEY = process.env.EXPO_PUBLIC_STRIPE_PUBLISHABLE_KEY || '';
export const WEBSITE_URL = DEMO ? API_URL : process.env.EXPO_PUBLIC_WEBSITE_URL || API_URL;
export const CODE_URL = 'https://github.com/elijah571/digital-banking-system';
