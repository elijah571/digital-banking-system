import React, { useState } from 'react';
import { ShieldAlert } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Button } from '../../components/buttons/Button';
import { ListFilters } from '../../components/common/ListFilters';
import { ListPanel } from '../../components/common/ListPanel';
import { Field } from '../../components/common/Field';
import { Modal } from '../../components/modals/Modal';
import { UnblockRequestModal } from '../../components/modals/UnblockRequestModal';
import { StatusBadge } from '../../components/feedback/StatusBadge';
import { useAllAccountsQuery, useReviewRiskAlertMutation, useRiskAlertsQuery, useUnblockRequestsQuery } from '../../store/api';
import { money } from '../../data';
import { hasPermission } from '../../utils/permissions';
import { localTime } from '../../utils/time';
import { highest, lowest, newest, oldest, useList } from '../../utils/useList';

const VIEWS = [['open', 'To review'], ['done', 'Reviewed']];
const SORTS = [newest('createdAt'), oldest('createdAt'), highest((row) => row.amount), lowest((row) => row.amount)];
const OUTCOMES = {
  FRAUD: ['Fraud', 'Someone else tried to use this account. Keep it blocked.', 'red'],
  SAFE: ['Safe', 'It was the customer, who made a mistake. You can then ask to unblock the account.', 'green'],
};

export function RiskAlertsPage({ currentUser, showToast }) {
  const [view, setView] = useState('open');
  const [reviewing, setReviewing] = useState(null);
  const [unblocking, setUnblocking] = useState(null);
  const mayDecide = hasPermission(currentUser, 'risk.alerts.resolve');
  const mayUnblock = hasPermission(currentUser, 'accounts.freeze');
  const query = useRiskAlertsQuery(view === 'done', { skip: !hasPermission(currentUser, 'risk.alerts.read'), refetchOnMountOrArgChange: true });
  const { data: accounts = [] } = useAllAccountsQuery(undefined, { skip: !hasPermission(currentUser, 'accounts.read'), refetchOnMountOrArgChange: true });
  const { data: waiting = [] } = useUnblockRequestsQuery('PENDING', { skip: !mayUnblock, refetchOnMountOrArgChange: true });

  const { rows, total, tools, pager } = useList(query.currentData || [], {
    textOf: (row) => `${row.id} ${row.senderAccountNumber} ${row.receiverAccountNumber} ${row.description || ''} ${row.note || ''}`,
    sorts: SORTS,
    about: view,
  });

  return (
    <div className="fade-in">
      <PageHeader title="Risk alerts"
        description="Transfers that were stopped after three wrong security codes. The money already went back to the sender, and the sender's account was blocked." />
      <ListFilters {...tools} placeholder="Account number or description" options={VIEWS} value={view} onChange={setView} />
      <ListPanel title={`${total} alert${total === 1 ? '' : 's'}`} icon={ShieldAlert}
        query={{ ...query, isLoading: !query.currentData && !query.isError && !query.isUninitialized }} rows={rows} pager={pager}
        empty={view === 'open' ? 'Nothing to review' : 'No reviewed alerts'}>
        <ul className="divide-y divide-slate-100">
          {rows.map((row) => {
            const account = accounts.find((item) => item.accountNumber === row.senderAccountNumber);
            const asked = waiting.some((item) => item.accountNumber === row.senderAccountNumber);
            return (
              <li key={row.id} className="flex flex-col gap-4 px-5 py-4 lg:flex-row lg:items-center lg:justify-between">
                <div className="min-w-0 text-xs leading-5 text-slate-500">
                  <p className="flex flex-wrap items-center gap-2 text-sm font-bold text-ink">
                    {money(row.amount)} · {row.description || 'Transfer'}
                    {row.outcome && <StatusBadge tone={OUTCOMES[row.outcome][2]}>{OUTCOMES[row.outcome][0]}</StatusBadge>}
                  </p>
                  <p className="break-words">
                    From {account?.accountHolderName || 'account'} ({row.senderAccountNumber}) to {row.receiverAccountNumber} · {localTime(row.createdAt)}
                  </p>
                  {row.note && <p className="break-words">Note: {row.note} · {localTime(row.reviewedAt)}</p>}
                  {account && <p>Sender&apos;s account now: <span className="font-semibold text-ink">{account.status.toLowerCase()}</span></p>}
                  {asked && <p className="font-semibold text-amber-700">Unblocking waits for a second person.</p>}
                </div>
                <div className="flex shrink-0 flex-wrap gap-2">
                  {!row.outcome && mayDecide && <Button onClick={() => setReviewing(row)}>Review</Button>}
                  {row.outcome === 'SAFE' && mayUnblock && !asked && account?.status === 'BLOCKED' && (
                    <Button variant="secondary" onClick={() => setUnblocking(account)}>Ask to unblock</Button>
                  )}
                </div>
              </li>
            );
          })}
        </ul>
      </ListPanel>

      {reviewing && <ReviewModal alert={reviewing} onClose={() => setReviewing(null)} showToast={showToast} />}
      {unblocking && <UnblockRequestModal account={unblocking} onClose={() => setUnblocking(null)} showToast={showToast} />}
    </div>
  );
}

function ReviewModal({ alert, onClose, showToast }) {
  const [outcome, setOutcome] = useState('');
  const [note, setNote] = useState('');
  const [error, setError] = useState('');
  const [review, state] = useReviewRiskAlertMutation();

  const submit = async (event) => {
    event.preventDefault();
    setError('');
    try {
      await review({ id: alert.id, outcome, note: note.trim() }).unwrap();
      showToast?.(outcome === 'SAFE' ? 'Saved as safe. You can ask to unblock the account under Reviewed.' : 'Saved as fraud. The account stays blocked.', 'success');
      onClose();
    } catch (failure) {
      setError(failure?.data?.detail || 'The review could not be saved. Refresh and try again.');
    }
  };

  return (
    <Modal title="Review this alert" subtitle={`${money(alert.amount)} from ${alert.senderAccountNumber}`}
      onClose={state.isLoading ? undefined : onClose} showClose={!state.isLoading}>
      <form onSubmit={submit} className="space-y-4">
        <fieldset className="space-y-2">
          <legend className="mb-2 text-xs font-semibold text-slate-700">What happened?</legend>
          {Object.entries(OUTCOMES).map(([value, [label, help]]) => (
            <label key={value} className={`flex cursor-pointer gap-3 rounded-xl border p-3 text-xs ${outcome === value ? 'border-ink bg-slate-50' : 'border-slate-200'}`}>
              <input type="radio" name="outcome" value={value} checked={outcome === value} onChange={() => setOutcome(value)} />
              <span><span className="font-semibold text-ink">{label}</span><span className="mt-0.5 block text-slate-500">{help}</span></span>
            </label>
          ))}
        </fieldset>
        <Field label="Note" as="textarea" maxLength={200} placeholder="How did you check?" value={note} onChange={(event) => setNote(event.target.value)} required />
        <p className="text-xs leading-5 text-slate-600">A review is final, and it moves no money.</p>
        {error && <p role="alert" className="rounded-xl bg-rose-50 p-3 text-xs text-rose-700">{error}</p>}
        <div className="flex gap-2">
          <Button variant="secondary" className="flex-1" disabled={state.isLoading} onClick={onClose}>Cancel</Button>
          <Button type="submit" className="flex-1" disabled={!outcome || !note.trim()} isLoading={state.isLoading} loadingText="Saving…">Save review</Button>
        </div>
      </form>
    </Modal>
  );
}

export default RiskAlertsPage;
