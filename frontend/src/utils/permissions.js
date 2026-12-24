export function hasPermission(user, permission) {
  if (!user || !permission) return false;
  const roles = user.roles || [];
  if (roles.includes('ROLE_SUPER_ADMIN') || user.role === 'ADMIN') return true;
  return (user.authorities || []).includes(permission);
}

export function isStaffUser(user) {
  return Boolean(user && (user.role === 'ADMIN' || user.roles?.length || user.role?.startsWith('ROLE_')));
}

export function isSuperAdmin(user) {
  return Boolean(user && (user.role === 'ADMIN' || user.roles?.includes('ROLE_SUPER_ADMIN')));
}

export const staffRoles = [
  ['USER', 'Customer'],
  ['ROLE_SUPER_ADMIN', 'Super admin'],
  ['ROLE_COMPLIANCE_OFFICER', 'Compliance officer'],
  ['ROLE_TREASURY_APPROVER', 'Treasury approver'],
  ['ROLE_FINANCE_RECON_ADMIN', 'Finance reconciliation'],
  ['ROLE_RISK_ANALYST', 'Risk analyst'],
  ['ROLE_CUSTOMER_SUPPORT', 'Customer support'],
  ['ROLE_AUDITOR', 'Auditor'],
];

export function roleLabel(role) {
  const name = role === 'ADMIN' ? 'ROLE_SUPER_ADMIN' : role;
  return staffRoles.find(([value]) => value === name)?.[1] || name || 'Unknown role';
}
