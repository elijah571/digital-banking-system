// The public demo is built with VITE_DEMO=true (compose.demo.yaml). A normal build has none of this on.
export const DEMO = import.meta.env.VITE_DEMO === 'true';

const VISITOR = /^visitor-[a-z0-9]{12}@visitor\.elipay\.example$/;

export const isVisitor = (email) => VISITOR.test(email || '');

// A new visitor of the demo gets a made-up email, so nobody types a real one. It is long and random, because whoever knows it can
// read its inbox.
export function newVisitorEmail() {
  const letters = 'abcdefghijklmnopqrstuvwxyz012345';
  const random = crypto.getRandomValues(new Uint8Array(12));
  return `visitor-${Array.from(random, (byte) => letters[byte % 32]).join('')}@visitor.elipay.example`;
}

// The simulated bank account that always has the customer's own name (DEMO_OWN_ACCOUNT in compose.demo.yaml).
export const DEMO_OWN_ACCOUNT = { bankCode: '001', bank: 'Simulated Bank Alpha', accountNumber: '0123456785' };
