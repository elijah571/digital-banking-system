import React from 'react';
import {
  Activity,
  ArrowRight,
  ArrowUpRight,
  BadgeCheck,
  Bell,
  CheckCheck,
  CircleHelp,
  FileCheck2,
  FileClock,
  Fingerprint,
  Grid2X2,
  LogOut,
  MessageSquare,
  ArrowLeftRight,
  Plus,
  ReceiptText,
  Send,
  Settings,
  ShieldAlert,
  UserCog,
  Users,
  Wallet,
  X,
} from 'lucide-react';
import { BrandMark } from './BrandMark';
import { hasPermission, isSuperAdmin } from '../../utils/permissions';
import { homeView, staffRole, STAFF_HOMES } from '../../utils/staffHomes';

const customerLinks = [
  { label: 'Overview', view: 'overview', icon: Grid2X2 },
  { label: 'My accounts', view: 'accounts', icon: Wallet },
  { label: 'Transfers', view: 'transfers', icon: Send },
  { label: 'Add money', view: 'add-money', icon: Plus },
  { label: 'Withdraw', view: 'withdraw', icon: ArrowUpRight },
  { label: 'Identity verification', view: 'kyc', icon: Fingerprint },
  { label: 'Upgrade account', view: 'account-upgrade', icon: BadgeCheck },
  { label: 'Transactions', view: 'transactions', icon: ReceiptText },
  { label: 'Beneficiaries', view: 'beneficiaries', icon: Users },
  { label: 'Notifications', view: 'notifications', icon: Bell },
  { label: 'Help and tickets', view: 'support', icon: CircleHelp },
];

const adminLinks = [
  { label: 'Approvals', view: 'approvals', icon: CheckCheck, permission: 'accounts.freeze' },
  { label: 'Support tickets', view: 'support-tickets', icon: MessageSquare, permission: 'support.read' },
  { label: 'KYC review', view: 'kyc-reviews', icon: FileCheck2, permission: 'kyc.read' },
  { label: 'Payout queue', view: 'payouts', icon: FileClock, badge: 'Queue', permission: 'payouts.read' },
  { label: 'Risk alerts', view: 'risk-alerts', icon: ShieldAlert, permission: 'risk.alerts.read' },
  { label: 'Audit log', view: 'audit-log', icon: FileCheck2, permission: 'audit.logs.read' },
  { label: 'Customers', view: 'customers', icon: Users, permission: 'customers.read' },
  { label: 'Accounts', view: 'admin-accounts', icon: Wallet, permission: 'accounts.read' },
  { label: 'Transactions', view: 'admin-transactions', icon: ReceiptText, permission: 'transactions.read' },
  { label: 'Staff', view: 'staff', icon: UserCog, permission: 'admin.users.read' },
  { label: 'Reconciliation', view: 'reconciliation', icon: Activity, permission: 'reconciliation.read' },
];

export function Sidebar({
  view,
  setView,
  adminMode,
  setAdminMode,
  open,
  onClose,
  unreadCount = 0,
  currentUser,
  isAdmin = false,
  onLogout,
}) {
  const links = adminMode
    ? [
        { label: STAFF_HOMES[staffRole(currentUser)]?.title || 'Dashboard', view: homeView(currentUser), icon: Grid2X2 },
        ...adminLinks.filter((link) => !link.permission || hasPermission(currentUser, link.permission)),
      ]
    : customerLinks;

  const navigate = (nextView) => {
    setView(nextView);
    onClose?.();
  };

  const initials = (currentUser?.fullName || 'U')
    .split(/\s+/)
    .map((part) => part[0])
    .join('')
    .slice(0, 2)
    .toUpperCase();

  return (
    <>
      {open && (
        <button
          className="fixed inset-0 z-30 bg-slate-950/40 xl:hidden"
          onClick={onClose}
          aria-label="Close navigation"
        />
      )}
      <aside
        className={`fixed inset-y-0 left-0 z-40 flex w-[248px] flex-col overflow-y-auto bg-ink px-4 pb-4 pt-5 text-white transition-transform duration-200 xl:sticky xl:top-0 xl:h-screen xl:translate-x-0 ${
          open ? 'translate-x-0' : '-translate-x-full'
        }`}
      >
        <div className="flex items-center justify-between px-2">
          <BrandMark />
          <button
            onClick={onClose}
            className="rounded-lg p-2 text-slate-400 hover:bg-white/10 xl:hidden"
            aria-label="Close navigation"
          >
            <X size={18} />
          </button>
        </div>

        {isAdmin && (
          <button
            onClick={() => {
              setAdminMode(!adminMode);
              navigate(adminMode ? 'overview' : homeView(currentUser));
            }}
            className="mt-6 flex min-h-10 w-full items-center justify-center gap-2 rounded-xl bg-brand px-3 text-[13px] font-semibold text-ink transition hover:bg-gold-600"
          >
            <ArrowLeftRight size={15} /> {adminMode ? 'Go to my banking' : 'Go to admin'}
          </button>
        )}

        <div className={`${isAdmin ? 'mt-6' : 'mt-9'} px-3 text-[10px] font-bold uppercase tracking-[0.18em] text-slate-500`}>
          {adminMode ? 'Operations' : 'Workspace'}
        </div>

        <nav className="mt-2 space-y-1">
          {links.map(({ label, view: linkView, icon: Icon, badge }) => {
            const linkBadge =
              linkView === 'notifications' && unreadCount > 0 ? unreadCount : badge;
            const isActive =
              view === linkView ||
              (linkView === 'transfers' &&
                ['transfer-review', 'verify', 'transfer-status'].includes(view));

            return (
              <button
                key={linkView}
                onClick={() => navigate(linkView)}
                className={`group flex w-full items-center gap-3 rounded-xl border-l-2 px-3 py-2.5 text-left text-[13px] font-medium transition ${
                  isActive
                    ? 'border-brand bg-white/10 text-white shadow-inner'
                    : 'border-transparent text-slate-400 hover:bg-white/[0.06] hover:text-white'
                }`}
              >
                <Icon
                  size={16}
                  strokeWidth={1.8}
                  className={
                    isActive
                      ? 'text-brand'
                      : 'text-slate-400 group-hover:text-slate-200'
                  }
                />
                <span className="flex-1">{label}</span>
                {linkBadge && (
                  <span className="rounded-md bg-rose-400/15 px-1.5 py-0.5 text-[10px] font-bold text-rose-200">
                    {linkBadge}
                  </span>
                )}
              </button>
            );
          })}
        </nav>

        {adminMode && isSuperAdmin(currentUser) && (
          <>
            <div className="mb-2 mt-6 px-3 text-[10px] font-bold uppercase tracking-[0.18em] text-slate-500">Team pages</div>
            <nav className="space-y-1" aria-label="Team pages">
              {Object.entries(STAFF_HOMES).filter(([role]) => role !== 'ROLE_SUPER_ADMIN').map(([role, home]) => (
                <button
                  key={role}
                  onClick={() => navigate(home.view)}
                  className={`flex w-full items-center rounded-xl border-l-2 px-3 py-2 text-left text-[13px] font-medium transition ${
                    view === home.view
                      ? 'border-brand bg-white/10 text-white'
                      : 'border-transparent text-slate-400 hover:bg-white/[0.06] hover:text-white'
                  }`}
                >
                  {home.title}
                </button>
              ))}
            </nav>
          </>
        )}

        {!adminMode && (
          <>
            <div className="mb-2 mt-8 px-3 text-[10px] font-bold uppercase tracking-[0.18em] text-slate-500">
              Preferences
            </div>
            <button
              onClick={() => navigate('settings')}
              className={`flex w-full items-center gap-3 rounded-xl border-l-2 px-3 py-2.5 text-left text-[13px] font-medium transition ${
                view === 'settings' || view === 'security'
                  ? 'border-brand bg-white/10 text-white'
                  : 'border-transparent text-slate-400 hover:bg-white/[0.06] hover:text-white'
              }`}
            >
              <Settings size={16} strokeWidth={1.8} /> Settings
            </button>
          </>
        )}

        <div className="mt-auto pt-4">
          <button
            onClick={() => navigate('support')}
            className="mb-4 w-full rounded-2xl border border-white/10 bg-white/[0.06] p-3.5 text-left transition hover:bg-white/10"
          >
            <div className="flex items-center gap-2 text-[12px] font-semibold">
              <CircleHelp size={15} className="text-green-300" /> Need a hand?
            </div>
            <p className="mt-1.5 text-[11px] leading-4 text-slate-400">
              Our support team is here when you need us.
            </p>
            <span className="mt-2 inline-flex items-center gap-1 text-[11px] font-semibold text-green-300">
              Visit help centre <ArrowRight size={12} />
            </span>
          </button>

          <div className="flex items-center gap-3 border-t border-white/10 px-2 pt-4">
            <div className="grid h-9 w-9 place-items-center rounded-full bg-slate-800 text-xs font-bold text-white">
              {initials}
            </div>
            <div className="min-w-0 flex-1">
              <div className="truncate text-[12px] font-semibold">
                {currentUser?.fullName || 'Your account'}
              </div>
              <div className="mt-0.5 truncate text-[10px] text-slate-400">
                {currentUser?.email || (adminMode ? 'Administrator' : 'Personal account')}
              </div>
            </div>

            <button
              title="Sign out"
              onClick={onLogout}
              className="rounded-lg p-1.5 text-slate-400 hover:bg-white/10 hover:text-white"
            >
              <LogOut size={16} />
            </button>
          </div>
        </div>
      </aside>
    </>
  );
}

export default Sidebar;
