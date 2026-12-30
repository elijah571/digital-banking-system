import React, { useState } from 'react';
import { Check, LockOpen, RefreshCw, Scale, UserCog, X } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Button } from '../../components/buttons/Button';
import { EmptyState } from '../../components/feedback/EmptyState';
import { StatusBadge } from '../../components/feedback/StatusBadge';
import { ApprovalDecisionModal } from '../../components/modals/ApprovalDecisionModal';
import { money } from '../../data';
import {
  useAccessRequestsQuery,
  useAdjustmentsQuery,
  useAllAccountsQuery,
  useApproveAccessRequestMutation,
  useApproveAdjustmentMutation,
  useApproveUnblockMutation,
  useRejectAccessRequestMutation,
  useRejectAdjustmentMutation,
  useRejectUnblockMutation,
  useUnblockRequestsQuery,
  useUsersQuery,
} from '../../store/api';
import { hasPermission, isSuperAdmin, roleLabel } from '../../utils/permissions';
import { ListFilters } from '../../components/common/ListFilters';
import { Pager } from '../../components/common/Pager';
import { localTime } from '../../utils/time';
import { newest, oldest, useList } from '../../utils/useList';

const STATUSES = [
  ['PENDING', 'Waiting'],
  ['APPROVED', 'Approved'],
  ['REJECTED', 'Rejected'],
  ['EXPIRED', 'Expired'],
];
const TONES = { PENDING: 'amber', APPROVED: 'green', REJECTED: 'red', EXPIRED: 'slate' };
const POLL_MS = 30000;
const SORTS = [newest('createdAt'), oldest('createdAt')];

const when = localTime;
const same = (a, b) => Boolean(a && b) && String(a).toLowerCase() === String(b).toLowerCase();
const errorText = (failure) =>
  failure?.data?.detail || failure?.data?.message || 'The decision could not be saved. Refresh the page and check the request.';

/** Two-person approvals. The backend checks every rule again; this page only shows who may decide what. */
export function ApprovalsPage({ currentUser, showToast }) {
  const superAdmin = isSuperAdmin(currentUser);
  const allowed = superAdmin || hasPermission(currentUser, 'accounts.freeze');
  const [status, setStatus] = useState('PENDING');
  const [decision, setDecision] = useState(null);
  const [error, setError] = useState('');

  const live = {
    skip: !superAdmin,
    refetchOnMountOrArgChange: true,
    pollingInterval: status === 'PENDING' ? POLL_MS : 0,
    skipPollingIfUnfocused: true,
  };
  const adjustments = useAdjustmentsQuery(status, live);
  const access = useAccessRequestsQuery(status, live);
  const unblocks = useUnblockRequestsQuery(status, { ...live, skip: !allowed });
  const { data: users = [] } = useUsersQuery(undefined, { skip: !allowed });
  const { data: accounts = [] } = useAllAccountsQuery(undefined, { skip: !allowed });

  const [approveAdjustment, approveAdjustmentState] = useApproveAdjustmentMutation();
  const [rejectAdjustment, rejectAdjustmentState] = useRejectAdjustmentMutation();
  const [approveAccess, approveAccessState] = useApproveAccessRequestMutation();
  const [rejectAccess, rejectAccessState] = useRejectAccessRequestMutation();
  const [approveUnblock, approveUnblockState] = useApproveUnblockMutation();
  const [rejectUnblock, rejectUnblockState] = useRejectUnblockMutation();
  const isSaving = [approveUnblockState, rejectUnblockState, approveAdjustmentState, rejectAdjustmentState, approveAccessState, rejectAccessState].some(
    (state) => state.isLoading
  );

  if (!allowed) {
    return (
      <Panel>
        <EmptyState title="No access" description="Your role cannot see or decide these requests." />
      </Panel>
    );
  }

  const personName = (id, email) => {
    if (!id) return '—';
    if (same(id, currentUser?.id)) return 'You';
    const person = users.find((user) => same(user.id, id));
    return person ? `${person.fullName} (${person.email})` : email || id;
  };

  const refresh = () => {
    unblocks.refetch();
    if (superAdmin) {
      adjustments.refetch();
      access.refetch();
    }
  };

  const open = (next) => {
    setError('');
    setDecision(next);
  };

  const confirm = async (reason) => {
    setError('');
    try {
      await decision.run(reason);
      showToast?.(decision.done, 'success');
      setDecision(null);
    } catch (failure) {
      setError(errorText(failure));
    }
  };

  const adjustmentItem = (item) => {
    const account = accounts.find((row) => row.accountNumber === item.accountNumber);
    const own = same(item.requestedBy, currentUser?.id);
    const ownAccount = same(account?.ownerId, currentUser?.id);
    const amount = money(item.amount, item.currency);
    const credit = item.direction === 'CREDIT';
    const facts = [
      ['Account', item.accountNumber],
      ['Account holder', account?.accountHolderName || 'Not found'],
      ['Change', `${credit ? 'Add' : 'Remove'} ${amount}`],
      ['Reason', item.reason],
      ['Asked by', personName(item.requestedBy)],
    ];
    return {
      id: item.id,
      title: `${credit ? 'Add' : 'Remove'} ${amount}`,
      detail: `${account?.accountHolderName || 'Account'} · ${item.accountNumber}`,
      reason: item.reason,
      raw: item,
      own,
      blocked: own ? 'You asked for this, so another super admin must approve it.'
        : ownAccount ? 'This is your own account, so another super admin must approve it.' : '',
      approve: () => open({
        type: 'approve',
        title: 'Approve balance adjustment',
        effect: `The money moves as soon as you approve. ${amount} will be ${credit ? 'added to' : 'removed from'} this account.`,
        facts,
        done: `Approved. ${amount} was ${credit ? 'added to' : 'removed from'} the account ending ${item.accountNumber.slice(-4)}.`,
        run: () => approveAdjustment(item.id).unwrap(),
      }),
      reject: () => open({
        type: 'reject',
        own,
        title: own ? 'Take back your request' : 'Reject balance adjustment',
        effect: 'No money will move.',
        needsReason: true,
        facts,
        done: own ? 'Your request was taken back. No money moved.' : 'Rejected. No money moved.',
        run: (reason) => rejectAdjustment({ id: item.id, reason }).unwrap(),
      }),
    };
  };

  const unblockItem = (item) => {
    const own = same(item.requestedBy, currentUser?.id);
    const ownAccount = same(item.ownerId, currentUser?.id);
    const facts = [
      ['Account holder', item.accountHolderName || 'Not found'],
      ['Account', item.accountNumber],
      ['Reason', item.reason],
      ['Asked by', personName(item.requestedBy, item.requestedByEmail)],
    ];
    return {
      id: item.id,
      title: `Unblock ${item.accountHolderName || 'account'}`,
      detail: item.accountNumber,
      reason: item.reason,
      raw: item,
      own,
      blocked: own ? 'You asked for this, so another member of staff must approve it.'
        : ownAccount ? 'This is your own account, so another member of staff must approve it.' : '',
      approve: () => open({
        type: 'approve',
        title: 'Approve unblocking',
        effect: 'The customer can move money again as soon as you approve.',
        facts,
        done: `Approved. The account ending ${item.accountNumber.slice(-4)} is active again.`,
        run: () => approveUnblock(item.id).unwrap(),
      }),
      reject: () => open({
        type: 'reject',
        own,
        title: own ? 'Take back your request' : 'Reject unblocking',
        effect: 'The account stays blocked.',
        needsReason: true,
        facts,
        done: own ? 'Your request was taken back.' : 'Rejected. The account stays blocked.',
        run: (reason) => rejectUnblock({ id: item.id, reason }).unwrap(),
      }),
    };
  };

  const accessItem = (item) => {
    const own = same(item.requestedBy, currentUser?.id);
    const ownAccess = same(item.userId, currentUser?.id);
    const person = users.find((user) => same(user.id, item.userId));
    const describe = (role, enabled) => `${roleLabel(role)}${enabled ? '' : ' (disabled)'}`;
    const before = describe(item.previousRole, item.previousEnabled);
    const after = describe(item.requestedRole, item.requestedEnabled);
    const facts = [
      ['Person', person?.fullName || item.email],
      ['Email', item.email],
      ['Access now', before],
      ['New access', after],
      ['Asked by', personName(item.requestedBy)],
    ];
    return {
      id: item.id,
      title: `${before} → ${after}`,
      detail: person ? `${person.fullName} · ${item.email}` : item.email,
      raw: item,
      own,
      blocked: own ? 'You asked for this, so another super admin must approve it.'
        : ownAccess ? 'This is your own access, so another super admin must approve it.' : '',
      approve: () => open({
        type: 'approve',
        title: 'Approve staff access',
        effect: `${item.email} will get this access as soon as you approve.`,
        facts,
        done: `Approved. ${item.email} is now: ${after}.`,
        run: () => approveAccess(item.id).unwrap(),
      }),
      reject: () => open({
        type: 'reject',
        own,
        title: own ? 'Take back your request' : 'Reject staff access',
        effect: 'Their access will stay as it is now.',
        facts,
        done: own ? 'Your request was taken back.' : 'Rejected. Their access did not change.',
        run: () => rejectAccess(item.id).unwrap(),
      }),
    };
  };

  return (
    <div className="fade-in">
      <PageHeader
        title="Approvals"
        description={superAdmin
          ? 'Balance adjustments, new staff access and unblocking an account need two people. One person asks, and another person approves.'
          : 'Unblocking an account needs two people. One person asks, and another person approves.'}
        actions={
          <Button
            variant="secondary"
            onClick={refresh}
            isLoading={adjustments.isFetching || access.isFetching || unblocks.isFetching}
            loadingText="Refreshing…"
          >
            <RefreshCw size={14} /> Refresh
          </Button>
        }
      />

      <div className="mb-5 flex flex-wrap gap-2" role="group" aria-label="Show requests by status">
        {STATUSES.map(([value, label]) => (
          <button
            key={value}
            type="button"
            aria-pressed={status === value}
            onClick={() => setStatus(value)}
            className={`min-h-10 rounded-xl px-4 text-xs font-semibold transition ${
              status === value ? 'bg-ink text-white' : 'border border-slate-200 bg-white text-slate-600 hover:bg-slate-50'
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      <div className="space-y-5">
        <RequestList
          title="Unblock accounts"
          icon={LockOpen}
          query={unblocks}
          status={status}
          toItem={unblockItem}
          personName={personName}
        />
        {superAdmin && (
          <>
            <RequestList
              title="Balance adjustments"
              icon={Scale}
              query={adjustments}
              status={status}
              toItem={adjustmentItem}
              personName={personName}
            />
            <RequestList
              title="Staff access"
              icon={UserCog}
              query={access}
              status={status}
              toItem={accessItem}
              personName={personName}
            />
          </>
        )}
      </div>

      {decision && (
        <ApprovalDecisionModal
          decision={decision}
          facts={decision.facts}
          onClose={() => setDecision(null)}
          onConfirm={confirm}
          isLoading={isSaving}
          error={error}
        />
      )}
    </div>
  );
}

function RequestList({ title, icon, query, status, toItem, personName }) {
  // currentData is empty while another status loads, so old rows never show under the new heading.
  const rows = query.currentData;
  const label = STATUSES.find(([value]) => value === status)[1].toLowerCase();
  const list = useList((rows || []).map(toItem).map((item) => ({ ...item, createdAt: item.raw.createdAt })), {
    textOf: (item) => `${item.title} ${item.detail} ${item.reason || ''} ${personName(item.raw.requestedBy, item.raw.requestedByEmail)}`,
    sorts: SORTS,
    about: status,
  });
  return (
    <Panel className="overflow-hidden">
      <div className="flex items-center justify-between gap-3 border-b border-slate-100 px-5 py-4">
        <h2 className="text-sm font-bold text-ink">{title}</h2>
        {rows && !query.isError && <StatusBadge tone={rows.length ? TONES[status] : 'slate'}>{`${rows.length} ${label}`}</StatusBadge>}
      </div>
      {query.isError ? (
        <p role="alert" className="p-5 text-sm text-rose-700">
          {query.error?.data?.detail || 'These requests could not be loaded. Refresh and try again.'}
        </p>
      ) : !rows ? (
        <p className="p-5 text-sm text-slate-500">Loading requests…</p>
      ) : rows.length === 0 ? (
        <EmptyState icon={icon} title={status === 'PENDING' ? 'Nothing is waiting' : `No ${label} requests`} />
      ) : (
        <>
          <ListFilters {...list.tools} placeholder="Name, account or reason" className="border-b border-slate-100 p-4" />
          {!list.total && <p className="p-6 text-center text-xs text-slate-500">No request matches.</p>}
          <ul className="divide-y divide-slate-100">
            {list.rows.map((item) => <RequestRow key={item.id} item={item} personName={personName} />)}
          </ul>
          <Pager {...list.pager} />
        </>
      )}
    </Panel>
  );
}

function RequestRow({ item, personName }) {
  const { raw } = item;
  const waiting = raw.status === 'PENDING';
  return (
    <li className="flex flex-col gap-4 px-5 py-4 lg:flex-row lg:items-center lg:justify-between">
      <div className="min-w-0 text-xs leading-5 text-slate-500">
        <p className="break-words text-sm font-bold text-ink">{item.title}</p>
        <p className="break-words text-slate-600">{item.detail}</p>
        {item.reason && <p className="break-words">Reason: {item.reason}</p>}
        <p className="break-words">
          Asked by {personName(raw.requestedBy, raw.requestedByEmail)} · {when(raw.createdAt)}
        </p>
        {waiting || raw.status === 'EXPIRED' ? (
          <p>{waiting ? 'Expires' : 'Expired'} {when(raw.expiresAt)}</p>
        ) : (
          <p className="break-words">
            {raw.status === 'APPROVED' ? 'Approved' : 'Rejected'} by {personName(raw.decidedBy, raw.decidedByEmail)} · {when(raw.decidedAt)}
            {raw.decisionReason ? ` · ${raw.decisionReason}` : ''}
          </p>
        )}
        {waiting && item.blocked && <p className="mt-1 font-semibold text-amber-700">{item.blocked}</p>}
      </div>
      {waiting && (
        <div className="flex shrink-0 gap-2">
          {!item.blocked && (
            <Button onClick={item.approve} aria-label={`Approve: ${item.title}, ${item.detail}`}>
              <Check size={15} /> Approve
            </Button>
          )}
          <Button variant="secondary" onClick={item.reject} aria-label={`${item.own ? 'Take back' : 'Reject'}: ${item.title}, ${item.detail}`}>
            <X size={15} /> {item.own ? 'Take back' : 'Reject'}
          </Button>
        </div>
      )}
    </li>
  );
}

export default ApprovalsPage;
