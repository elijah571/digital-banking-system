import { roleLabel } from './permissions';

// Each staff role has its own first page. The super admin's page is the operations overview.
export const STAFF_HOMES = {
  ROLE_SUPER_ADMIN: { view: 'ops-dashboard', title: 'Operations overview' },
  ROLE_COMPLIANCE_OFFICER: { view: 'home-compliance', title: 'Compliance' },
  ROLE_TREASURY_APPROVER: { view: 'home-treasury', title: 'Treasury' },
  ROLE_FINANCE_RECON_ADMIN: { view: 'home-finance', title: 'Finance' },
  ROLE_RISK_ANALYST: { view: 'home-risk', title: 'Risk' },
  ROLE_CUSTOMER_SUPPORT: { view: 'home-support', title: 'Customer support' },
  ROLE_AUDITOR: { view: 'home-audit', title: 'Audit' },
};

export function staffRole(user) {
  if (!user) return null;
  const role = user.role === 'ADMIN' ? 'ROLE_SUPER_ADMIN' : user.role;
  return STAFF_HOMES[role] ? role : null;
}

/** The first page for this user: their own staff page, or the customer overview. */
export function homeView(user) {
  return STAFF_HOMES[staffRole(user)]?.view || 'overview';
}

export function roleOfHome(view) {
  return Object.keys(STAFF_HOMES).find((role) => STAFF_HOMES[role].view === view) || null;
}

export function homeTitle(role) {
  return STAFF_HOMES[role]?.title || roleLabel(role);
}
