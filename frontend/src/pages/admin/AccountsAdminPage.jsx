import React, { useState } from 'react';
import { Wallet } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Button } from '../../components/buttons/Button';
import { ListPanel } from '../../components/common/ListPanel';
import { ListFilters } from '../../components/common/ListFilters';
import { Modal } from '../../components/modals/Modal';
import { StatusBadge } from '../../components/feedback/StatusBadge';
import { UnblockRequestModal } from '../../components/modals/UnblockRequestModal';
import { useSearchAccountsQuery, useBlockAccountMutation, useUnblockRequestsQuery } from '../../store/api';
import { money } from '../../data';
import { hasPermission } from '../../utils/permissions';
import { isSharedLogin } from '../../utils/demo';
import { localTime } from '../../utils/time';
import { useServerList } from '../../utils/useList';

const STATUSES = [['', 'All'], ['ACTIVE', 'Active'], ['BLOCKED', 'Blocked'], ['CLOSED', 'Closed']];
const SORTS = [['NEWEST', 'Newest first'], ['OLDEST', 'Oldest first'], ['NAME', 'Name A to Z'], ['HIGHEST', 'Highest balance'], ['LOWEST', 'Lowest balance']];
const TONES = { ACTIVE: 'green', BLOCKED: 'red', CLOSED: 'slate' };

export function AccountsAdminPage({ currentUser, showToast }) {
  const [status, setStatus] = useState('');
  const [blocking, setBlocking] = useState(null);
  const [unblocking, setUnblocking] = useState(null);
  const [error, setError] = useState('');
  const { params, tools, pager } = useServerList({ sorts: SORTS, about: status });
  const query = useSearchAccountsQuery({ ...params, ...(status ? { status } : {}) }, { skip: !hasPermission(currentUser, 'accounts.read'), refetchOnMountOrArgChange: true });
  const [block, blockState] = useBlockAccountMutation();
  const mayBlock = hasPermission(currentUser, 'accounts.freeze');
  const { data: waiting = [] } = useUnblockRequestsQuery('PENDING', { skip: !mayBlock, refetchOnMountOrArgChange: true });
  const { rows = [], total = 0 } = query.data || {};
  // The shared demo logins do not see emails and phone numbers, and the bank does not search in them either.
  const hidden = isSharedLogin(currentUser?.email) && !currentUser?.roles?.includes('ROLE_SUPER_ADMIN');

  const confirm = async () => {
    setError('');
    try {
      await block(blocking.accountNumber).unwrap();
      showToast?.(`Account ending ${blocking.accountNumber.slice(-4)} is blocked.`, 'success');
      setBlocking(null);
    } catch (failure) {
      setError(failure?.data?.detail || 'The account could not be blocked. Refresh and try again.');
    }
  };

  return (
    <div className="fade-in">
      <PageHeader title="Accounts" description="All accounts in the bank, with their balance and status." />
      <ListFilters {...tools} placeholder={hidden ? 'Name or account number' : 'Name, email, phone or account number'} options={STATUSES} value={status} onChange={setStatus} />
      <ListPanel title={`${total} account${total === 1 ? '' : 's'}`} icon={Wallet} query={query} rows={rows} pager={pager(total)} empty="No account matches">
        <div className="overflow-x-auto">
          <table className="w-full min-w-[820px] text-left text-xs">
            <thead>
              <tr className="border-b border-slate-100 text-[10px] font-bold uppercase tracking-wider text-slate-500">
                <th className="px-5 py-3">Owner</th><th className="px-4 py-3">Account</th><th className="px-4 py-3">Balance</th>
                <th className="px-4 py-3">Daily limit</th><th className="px-4 py-3">Opened</th><th className="px-4 py-3">Status</th>
                {mayBlock && <th className="px-5 py-3 text-right">Action</th>}
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.id} className="border-b border-slate-50 last:border-0">
                  <td className="px-5 py-3.5"><p className="font-semibold text-ink">{row.accountHolderName}</p><p className="mt-0.5 text-slate-500">{row.email}</p></td>
                  <td className="px-4 py-3.5"><p className="font-mono text-ink">{row.accountNumber}</p><p className="mt-0.5 text-slate-500">{row.accountType} · {row.accountTier}</p></td>
                  <td className="whitespace-nowrap px-4 py-3.5 font-semibold text-ink">{money(row.balance)}</td>
                  <td className="whitespace-nowrap px-4 py-3.5 text-slate-600">{row.dailyTransactionLimit ? money(row.dailyTransactionLimit) : '—'}</td>
                  <td className="px-4 py-3.5 text-slate-600">{localTime(row.createdAt)}</td>
                  <td className="px-4 py-3.5"><StatusBadge tone={TONES[row.status]}>{row.status}</StatusBadge></td>
                  {mayBlock && (
                    <td className="px-5 py-3.5 text-right">
                      {row.status === 'ACTIVE' && (
                        <button type="button" className="min-h-8 font-semibold text-rose-700 hover:text-rose-800"
                          onClick={() => { setError(''); setBlocking(row); }}>Block</button>
                      )}
                      {row.status === 'BLOCKED' && (waiting.some((item) => item.accountNumber === row.accountNumber)
                        ? <span className="text-amber-700">Waiting for approval</span>
                        : <button type="button" className="min-h-8 font-semibold text-gold-800 hover:text-gold-900" onClick={() => setUnblocking(row)}>Ask to unblock</button>)}
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </ListPanel>

      {unblocking && <UnblockRequestModal account={unblocking} onClose={() => setUnblocking(null)} showToast={showToast} />}

      {blocking && (
        <Modal title="Block this account?" subtitle={`${blocking.accountHolderName} · ${blocking.accountNumber}`}
          onClose={blockState.isLoading ? undefined : () => setBlocking(null)} showClose={!blockState.isLoading}>
          <p className="text-xs leading-5 text-slate-600">The customer cannot move money until two members of staff unblock the account.</p>
          {error && <p role="alert" className="mt-3 rounded-xl bg-rose-50 p-3 text-xs text-rose-700">{error}</p>}
          <div className="mt-5 flex gap-2">
            <Button variant="secondary" className="flex-1" disabled={blockState.isLoading} onClick={() => setBlocking(null)}>Cancel</Button>
            <Button variant="danger" className="flex-1" isLoading={blockState.isLoading} loadingText="Blocking…" onClick={confirm}>Block account</Button>
          </div>
        </Modal>
      )}
    </div>
  );
}

export default AccountsAdminPage;
