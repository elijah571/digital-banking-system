import React, { useState } from 'react';
import { ArrowRight, MessageSquare, Banknote, Ban, FileCheck2, FileClock, Fingerprint, LockOpen, RefreshCw, Scale, Search, ShieldAlert, Users, XCircle } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Button } from '../../components/buttons/Button';
import { Field } from '../../components/common/Field';
import { ListPanel } from '../../components/common/ListPanel';
import { Metric } from '../../components/common/Metric';
import { Panel } from '../../components/common/Panel';
import { StatusBadge } from '../../components/feedback/StatusBadge';
import {
  useAdminAuditQuery,
  useAllAccountsQuery,
  useAllTransactionsQuery,
  useKycReviewsQuery,
  useManualReviewPayoutsQuery,
  usePendingPayoutsQuery,
  useReconciliationQuery,
  useRiskAlertsQuery,
  useStaffTicketsQuery,
  useUnblockRequestsQuery,
  useUsersQuery,
} from '../../store/api';
import { money } from '../../data';
import { hasPermission } from '../../utils/permissions';
import { homeTitle } from '../../utils/staffHomes';
import { categoryLabel } from '../../utils/tickets';
import { localTime } from '../../utils/time';

// What each role sees first: its numbers, its list of work, and the pages it uses most.
const HOMES = {
  ROLE_COMPLIANCE_OFFICER: {
    description: 'Check who your customers are, and stop accounts that should not move money.',
    metrics: ['kyc', 'flagged', 'blocked'],
    lists: ['kyc', 'flagged', 'unblocks'],
    links: ['kyc-reviews', 'approvals', 'risk-alerts', 'admin-accounts', 'customers', 'audit-log'],
  },
  ROLE_TREASURY_APPROVER: {
    description: 'Approve money that leaves the bank, and fix payouts that are stuck.',
    metrics: ['payouts', 'payoutValue', 'stuck', 'ledger'],
    lists: ['payouts', 'stuck'],
    links: ['payouts', 'reconciliation', 'admin-transactions', 'audit-log'],
  },
  ROLE_FINANCE_RECON_ADMIN: {
    description: 'Make sure the books are balanced and every payout is accounted for.',
    metrics: ['ledger', 'stuck', 'payouts', 'failed'],
    lists: ['issues', 'stuck'],
    links: ['reconciliation', 'admin-transactions', 'payouts', 'audit-log'],
  },
  ROLE_RISK_ANALYST: {
    description: 'Review transfers that the security check stopped, and block accounts in danger.',
    metrics: ['flagged', 'flaggedValue', 'blocked', 'failed'],
    lists: ['flagged', 'unblocks', 'payouts'],
    links: ['risk-alerts', 'approvals', 'admin-transactions', 'admin-accounts', 'audit-log'],
  },
  ROLE_CUSTOMER_SUPPORT: {
    description: 'Answer customers, and see what happened to their money.',
    metrics: ['tickets', 'blocked', 'failed'],
    lists: ['tickets', 'lookup', 'failed'],
    links: ['support-tickets', 'customers', 'admin-accounts', 'admin-transactions', 'payouts'],
  },
  ROLE_AUDITOR: {
    description: 'See everything and change nothing. Your role is read only.',
    metrics: ['ledger', 'kyc', 'payouts', 'flagged'],
    lists: ['audit', 'issues'],
    links: ['audit-log', 'reconciliation', 'admin-transactions', 'kyc-reviews', 'support-tickets', 'payouts', 'customers'],
  },
};

const LINKS = {
  'support-tickets': ['Support tickets', MessageSquare, 'support.read'],
  approvals: ['Approvals', LockOpen, 'accounts.freeze'],
  'kyc-reviews': ['KYC review', Fingerprint, 'kyc.read'],
  'risk-alerts': ['Risk alerts', ShieldAlert, 'risk.alerts.read'],
  'admin-accounts': ['Accounts', Scale, 'accounts.read'],
  'admin-transactions': ['Transactions', Banknote, 'transactions.read'],
  customers: ['Customers', Users, 'customers.read'],
  payouts: ['Payout queue', FileClock, 'payouts.read'],
  reconciliation: ['Reconciliation', Scale, 'reconciliation.read'],
  'audit-log': ['Audit log', FileCheck2, 'audit.logs.read'],
};

const MAX_ROWS = 6;
const sum = (rows) => rows.reduce((total, row) => total + (Number(row.amount) || 0), 0);

export function StaffHomePage({ role, currentUser, setView }) {
  const home = HOMES[role];
  const uses = (...names) => names.some((name) => home.metrics.includes(name) || home.lists.includes(name));
  const may = (permission) => hasPermission(currentUser, permission);
  const fresh = (needed, permission) => ({ skip: !needed || !may(permission), refetchOnMountOrArgChange: true });

  const kyc = useKycReviewsQuery(undefined, fresh(uses('kyc'), 'kyc.read'));
  const payouts = usePendingPayoutsQuery({ state: 'PENDING_APPROVAL' }, fresh(uses('payouts', 'payoutValue'), 'payouts.read'));
  const stuck = useManualReviewPayoutsQuery({ limit: 100 }, fresh(uses('stuck'), 'payouts.read'));
  const transactions = useAllTransactionsQuery(undefined, fresh(uses('failed'), 'transactions.read'));
  const alerts = useRiskAlertsQuery(false, fresh(uses('flagged', 'flaggedValue'), 'risk.alerts.read'));
  const unblocks = useUnblockRequestsQuery('PENDING', fresh(uses('unblocks'), 'accounts.freeze'));
  const accounts = useAllAccountsQuery(undefined, fresh(uses('blocked', 'lookup'), 'accounts.read'));
  const users = useUsersQuery(undefined, fresh(uses('customers', 'lookup'), 'customers.read'));
  const ledger = useReconciliationQuery(undefined, fresh(uses('ledger', 'issues'), 'reconciliation.read'));
  const audit = useAdminAuditQuery({ limit: 20 }, fresh(uses('audit'), 'audit.logs.read'));
  const tickets = useStaffTicketsQuery('WAITING', fresh(uses('tickets'), 'support.read'));
  const queries = [tickets, kyc, payouts, stuck, transactions, alerts, unblocks, accounts, users, ledger, audit].filter((query) => !query.isUninitialized);

  const flagged = alerts.data || [];
  const failed = (transactions.data || []).filter((row) => row.status === 'FAILED');
  const blocked = (accounts.data || []).filter((row) => row.status === 'BLOCKED');
  const kycRows = kyc.data || [];
  const customers = (users.data || []).filter((user) => user.role === 'USER');
  const show = (query, value) => (query.isUninitialized || query.isError ? '—' : query.isLoading ? '…' : String(value));

  const metrics = {
    tickets: ['Tickets waiting for us', show(tickets, tickets.data?.length), MessageSquare, 'amber'],
    kyc: ['Waiting for KYC review', show(kyc, kycRows.length), Fingerprint, 'amber'],
    flagged: ['Alerts to review', show(alerts, flagged.length), ShieldAlert, 'amber'],
    flaggedValue: ['Value stopped', show(alerts, money(sum(flagged))), Banknote, 'gold'],
    failed: ['Failed transfers', show(transactions, failed.length), XCircle, 'amber'],
    blocked: ['Blocked accounts', show(accounts, blocked.length), Ban, 'amber'],
    payouts: ['Payouts to approve', show(payouts, payouts.data?.length), FileClock, 'gold'],
    payoutValue: ['Value to approve', show(payouts, money(sum(payouts.data || []))), Banknote, 'green'],
    stuck: ['Payouts needing a decision', show(stuck, stuck.data?.length), ShieldAlert, 'amber'],
    ledger: ['Ledger', show(ledger, ledger.data?.clean ? 'Balanced' : `${ledger.data?.issues?.length || 0} issues`), Scale, 'green'],
    customers: ['Customers', show(users, customers.length), Users, 'gold'],
  };

  const payoutRow = (row) => (
    <Row key={row.payoutId} title={`${money(row.amount, row.currency)} to ${row.destinationAccountName || 'bank account'}`}
      detail={`Payout ${row.payoutId} · bank ${row.bankCode} · account ending ${row.destinationAccountNumber?.slice(-4) || '—'}`}
      note={row.failureReason} />
  );
  const transactionRow = (row) => (
    <Row key={row.id} title={`${money(row.amount)} · ${row.description || 'Transfer'}`}
      detail={`${row.senderAccountNumber || '—'} → ${row.receiverAccountNumber || '—'} · ${localTime(row.createdAt)}`}
      note={row.failureReason} badge={row.status} />
  );
  const open = (view) => (may(LINKS[view][2]) ? { action: 'Open', onAction: () => setView(view) } : {});

  const lists = {
    tickets: () => (
      <ListPanel title="Customers waiting for an answer" icon={MessageSquare} query={tickets} rows={tickets.data || []} empty="No customer is waiting" {...open('support-tickets')}>
        <Rows>{(tickets.data || []).slice(0, MAX_ROWS).map((row) => (
          <Row key={row.id} title={row.subject} detail={`${row.customerName} · ${localTime(row.updatedAt)}`} badge={categoryLabel(row.category)} tone="slate" />
        ))}</Rows>
      </ListPanel>
    ),
    kyc: () => (
      <ListPanel title="People waiting for a check" icon={Fingerprint} query={kyc} rows={kycRows} empty="Nobody is waiting" {...open('kyc-reviews')}>
        <Rows>{kycRows.slice(0, MAX_ROWS).map((row) => (
          <Row key={row.ownerId} title={row.customerName || `Customer ${row.ownerId.slice(0, 8)}`}
            detail={`Sent ${localTime(row.submittedAt)}`} badge={row.identityStatus === 'PENDING_REVIEW' ? 'Identity' : 'Account upgrade'} tone="amber" />
        ))}</Rows>
      </ListPanel>
    ),
    flagged: () => (
      <ListPanel title="Risk alerts to review" subtitle="Stopped transfers. The money went back to the sender." icon={ShieldAlert} query={alerts} rows={flagged} empty="Nothing to review" {...open('risk-alerts')}>
        <Rows>{flagged.slice(0, MAX_ROWS).map((row) => transactionRow({ ...row, failureReason: null }))}</Rows>
      </ListPanel>
    ),
    unblocks: () => (
      <ListPanel title="Accounts waiting to be unblocked" icon={LockOpen} query={unblocks} rows={unblocks.data || []} empty="Nobody is waiting" {...open('approvals')}>
        <Rows>{(unblocks.data || []).slice(0, MAX_ROWS).map((row) => (
          <Row key={row.id} title={row.accountHolderName || row.accountNumber} detail={`${row.accountNumber} · ${row.reason}`} />
        ))}</Rows>
      </ListPanel>
    ),
    failed: () => (
      <ListPanel title="Latest failed transfers" icon={XCircle} query={transactions} rows={failed} empty="No failed transfers" {...open('admin-transactions')}>
        <Rows>{failed.slice(0, MAX_ROWS).map(transactionRow)}</Rows>
      </ListPanel>
    ),
    payouts: () => (
      <ListPanel title="Payouts waiting for approval" icon={FileClock} query={payouts} rows={payouts.data || []} empty="No payouts are waiting" {...open('payouts')}>
        <Rows>{(payouts.data || []).slice(0, MAX_ROWS).map(payoutRow)}</Rows>
      </ListPanel>
    ),
    stuck: () => (
      <ListPanel title="Payouts that need a decision" subtitle="The bank provider could not finish them" icon={Banknote} query={stuck} rows={stuck.data || []} empty="No payout is stuck" {...open('payouts')}>
        <Rows>{(stuck.data || []).slice(0, MAX_ROWS).map(payoutRow)}</Rows>
      </ListPanel>
    ),
    issues: () => (
      <ListPanel title="Problems in the books" icon={Scale} query={ledger} rows={ledger.data?.issues || []} empty="The ledger is balanced" {...open('reconciliation')}>
        <Rows>{(ledger.data?.issues || []).slice(0, MAX_ROWS).map((issue, index) => <Row key={`${index}-${issue}`} title={issue} />)}</Rows>
      </ListPanel>
    ),
    audit: () => (
      <ListPanel title="Latest activity" icon={FileCheck2} query={audit} rows={audit.data?.entries || []} empty="No activity yet" {...open('audit-log')}>
        <Rows>{(audit.data?.entries || []).slice(0, MAX_ROWS).map((entry, index) => (
          <Row key={`${entry.source}-${entry.id || index}`} title={String(entry.action || 'Event').replaceAll('_', ' ').toLowerCase()}
            detail={`${entry.actor || 'System'} · ${localTime(entry.occurredAt)}`} badge={entry.source} tone="slate" />
        ))}</Rows>
      </ListPanel>
    ),
    lookup: () => <CustomerLookup users={customers} accounts={accounts.data || []} query={users} />,
  };

  return (
    <div className="fade-in">
      <PageHeader
        title={homeTitle(role)}
        description={home.description}
        actions={
          <Button variant="secondary" onClick={() => queries.forEach((query) => query.refetch())}
            isLoading={queries.some((query) => query.isFetching)} loadingText="Refreshing…">
            <RefreshCw size={14} /> Refresh
          </Button>
        }
      />

      <div className={`mb-5 grid gap-4 sm:grid-cols-2 ${home.metrics.length === 4 ? 'xl:grid-cols-4' : 'xl:grid-cols-3'}`}>
        {home.metrics.map((name) => {
          const [label, value, icon, color] = metrics[name];
          return <Metric key={name} label={label} value={value} icon={icon} color={color} />;
        })}
      </div>

      <div className="grid items-start gap-5 xl:grid-cols-2">
        {home.lists.map((name) => <React.Fragment key={name}>{lists[name]()}</React.Fragment>)}
      </div>

      <h2 className="mb-3 mt-7 text-sm font-bold text-ink">Your pages</h2>
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        {home.links.filter((view) => may(LINKS[view][2])).map((view) => {
          const [label, Icon] = LINKS[view];
          return (
            <button key={view} type="button" onClick={() => setView(view)}
              className="flex min-h-14 items-center gap-3 rounded-2xl border border-slate-200/80 bg-white px-4 text-left text-xs font-semibold text-ink shadow-panel transition hover:bg-slate-50">
              <Icon size={16} className="text-slate-500" />
              <span className="flex-1">{label}</span>
              <ArrowRight size={14} className="text-slate-400" />
            </button>
          );
        })}
      </div>
    </div>
  );
}

function Rows({ children }) {
  return <ul className="divide-y divide-slate-100">{children}</ul>;
}

function Row({ title, detail, note, badge, tone }) {
  return (
    <li className="flex items-center justify-between gap-4 px-5 py-3.5">
      <div className="min-w-0 text-xs leading-5 text-slate-500">
        <p className="break-words font-semibold text-ink">{title}</p>
        {detail && <p className="break-words">{detail}</p>}
        {note && <p className="break-words text-rose-700">{note}</p>}
      </div>
      {badge && <span className="shrink-0"><StatusBadge tone={tone}>{badge}</StatusBadge></span>}
    </li>
  );
}

function CustomerLookup({ users, accounts, query }) {
  const [text, setText] = useState('');
  const wanted = text.trim().toLowerCase();
  const found = wanted.length < 3 ? [] : users
    .map((user) => ({ user, account: accounts.find((row) => row.ownerId === user.id) }))
    .filter(({ user, account }) => `${user.fullName} ${user.email} ${account?.accountNumber || ''} ${account?.phone || ''}`.toLowerCase().includes(wanted))
    .slice(0, MAX_ROWS);
  return (
    <Panel className="overflow-hidden">
      <div className="border-b border-slate-100 p-5">
        <Field label="Find a customer" placeholder="Name, email, phone or account number" value={text}
          onChange={(event) => setText(event.target.value)} hint="Type at least 3 letters or numbers" />
      </div>
      {query.isError ? (
        <p role="alert" className="p-5 text-sm text-rose-700">The customer list could not be loaded.</p>
      ) : found.length ? (
        <Rows>{found.map(({ user, account }) => (
          <Row key={user.id} title={user.fullName}
            detail={`${user.email} · ${account ? `${account.accountNumber} · ${money(account.balance)}` : 'No account yet'}`}
            badge={!user.enabled ? 'Disabled' : account?.status === 'BLOCKED' ? 'Blocked' : 'Active'} />
        ))}</Rows>
      ) : (
        <p className="flex items-center gap-2 p-5 text-sm text-slate-500">
          <Search size={15} /> {wanted.length < 3 ? 'Results show here.' : 'No customer matches.'}
        </p>
      )}
    </Panel>
  );
}

export default StaffHomePage;
