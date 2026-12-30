import React, { useState } from 'react';
import { ReceiptText } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { ListPanel } from '../../components/common/ListPanel';
import { ListFilters } from '../../components/common/ListFilters';
import { Modal } from '../../components/modals/Modal';
import { StatusBadge } from '../../components/feedback/StatusBadge';
import { useSearchTransactionsQuery } from '../../store/api';
import { money } from '../../data';
import { hasPermission } from '../../utils/permissions';
import { localTime } from '../../utils/time';
import { useServerList } from '../../utils/useList';

const GROUPS = [['', 'All'], ['done', 'Completed'], ['open', 'In progress'], ['FLAGGED', 'Stopped'], ['failed', 'Failed']];
const groupOf = (status) => {
  if (status === 'COMPLETED') return 'done';
  if (status === 'FLAGGED') return 'FLAGGED';
  return ['FAILED', 'EXPIRED'].includes(status) ? 'failed' : 'open';
};
const STATUSES = { done: 'COMPLETED', open: 'PROCESSING,PENDING,PENDING_VERIFICATION,SETTLING,REFUNDING', FLAGGED: 'FLAGGED', failed: 'FAILED,EXPIRED' };
const SORTS = [['NEWEST', 'Newest first'], ['OLDEST', 'Oldest first'], ['HIGHEST', 'Highest amount'], ['LOWEST', 'Lowest amount']];
const TONES = { done: 'green', open: 'amber', FLAGGED: 'amber', failed: 'red' };

export function TransactionsAdminPage({ currentUser }) {
  const [group, setGroup] = useState('');
  const [selected, setSelected] = useState(null);
  const { params, tools, pager } = useServerList({ sorts: SORTS, about: group });
  const query = useSearchTransactionsQuery({ ...params, ...(group ? { status: STATUSES[group] } : {}) }, { skip: !hasPermission(currentUser, 'transactions.read'), refetchOnMountOrArgChange: true });
  const { rows = [], total = 0 } = query.data || {};

  return (
    <div className="fade-in">
      <PageHeader title="Transactions" description="All transfers inside the bank. Payouts to other banks are not in this list." />
      <ListFilters {...tools} placeholder="Reference, account number or description" options={GROUPS} value={group} onChange={setGroup} />
      <ListPanel title={`${total} transaction${total === 1 ? '' : 's'}`} icon={ReceiptText} query={query} rows={rows} pager={pager(total)} empty="No transaction matches">
        <div className="overflow-x-auto">
          <table className="w-full min-w-[780px] text-left text-xs">
            <thead>
              <tr className="border-b border-slate-100 text-[10px] font-bold uppercase tracking-wider text-slate-500">
                <th className="px-5 py-3">Description</th><th className="px-4 py-3">From</th><th className="px-4 py-3">To</th>
                <th className="px-4 py-3">Amount</th><th className="px-4 py-3">Time</th><th className="px-4 py-3">Status</th><th className="px-5 py-3 text-right">Action</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.id} className="border-b border-slate-50 last:border-0">
                  <td className="max-w-[220px] truncate px-5 py-3.5 font-semibold text-ink">{row.description || 'Transfer'}</td>
                  <td className="px-4 py-3.5 font-mono text-slate-600">{row.senderAccountNumber || '—'}</td>
                  <td className="px-4 py-3.5 font-mono text-slate-600">{row.receiverAccountNumber || '—'}</td>
                  <td className="whitespace-nowrap px-4 py-3.5 font-semibold text-ink">{money(row.amount)}</td>
                  <td className="px-4 py-3.5 text-slate-600">{localTime(row.createdAt)}</td>
                  <td className="px-4 py-3.5"><StatusBadge tone={TONES[groupOf(row.status)]}>{row.status}</StatusBadge></td>
                  <td className="px-5 py-3.5 text-right">
                    <button type="button" className="min-h-8 font-semibold text-gold-800 hover:text-gold-900" onClick={() => setSelected(row)}>View</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </ListPanel>

      {selected && (
        <Modal title={money(selected.amount)} subtitle={selected.description || 'Transfer'} onClose={() => setSelected(null)}>
          <dl className="divide-y divide-slate-100 text-xs">
            {[
              ['Status', selected.status],
              ...(selected.failureReason ? [['Why it failed', selected.failureReason]] : []),
              ['From', selected.senderAccountNumber],
              ['To', selected.receiverAccountNumber],
              ['Type', selected.type],
              ['Reference', selected.referenceNumber],
              ['Transaction id', selected.id],
              ['Started', localTime(selected.createdAt)],
              ['Finished', localTime(selected.completedAt)],
            ].map(([label, value]) => (
              <div key={label} className="flex justify-between gap-4 py-2.5">
                <dt className="shrink-0 text-slate-500">{label}</dt>
                <dd className="min-w-0 break-words text-right font-semibold text-ink">{value || '—'}</dd>
              </div>
            ))}
          </dl>
        </Modal>
      )}
    </div>
  );
}

export default TransactionsAdminPage;
