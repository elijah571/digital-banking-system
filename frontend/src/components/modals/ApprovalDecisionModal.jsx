import React, { useState } from 'react';
import { Modal } from './Modal';
import { Button } from '../buttons/Button';
import { Field } from '../common/Field';

/** Shows the full request again before a decision, so nobody approves with one wrong click. */
export function ApprovalDecisionModal({ decision, facts = [], onClose, onConfirm, isLoading = false, error = '' }) {
  const [reason, setReason] = useState('');
  const { type, title, effect, needsReason, own, confirmLabel, reasonPlaceholder } = decision;
  const approving = type === 'approve';

  const handleSubmit = (event) => {
    event.preventDefault();
    if (isLoading || (needsReason && !reason.trim())) return;
    onConfirm(reason.trim());
  };

  return (
    <Modal onClose={isLoading ? undefined : onClose} title={title} showClose={!isLoading}>
      <form onSubmit={handleSubmit} className="space-y-4">
        <dl className="divide-y divide-slate-100 rounded-xl border border-slate-200 px-4">
          {facts.map(([label, value]) => (
            <div key={label} className="flex items-start justify-between gap-4 py-2.5 text-xs">
              <dt className="shrink-0 text-slate-500">{label}</dt>
              <dd className="min-w-0 break-words text-right font-semibold text-ink">{value}</dd>
            </div>
          ))}
        </dl>

        <p className="text-xs leading-5 text-slate-600">{effect}</p>

        {needsReason && (
          <Field
            label="Reason"
            as="textarea"
            maxLength={200}
            placeholder={reasonPlaceholder || (own ? 'Why are you taking this back?' : 'Why are you rejecting this?')}
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            disabled={isLoading}
            required
          />
        )}

        {error && (
          <p role="alert" className="rounded-xl bg-rose-50 p-3 text-xs text-rose-700">
            {error}
          </p>
        )}

        <div className="flex gap-2 pt-1">
          <Button variant="secondary" className="flex-1" disabled={isLoading} onClick={onClose}>
            Cancel
          </Button>
          <Button
            type="submit"
            variant={approving ? 'primary' : 'danger'}
            className="flex-1"
            disabled={needsReason && !reason.trim()}
            isLoading={isLoading}
            loadingText="Saving…"
          >
            {confirmLabel || (approving ? 'Approve' : own ? 'Take back' : 'Reject')}
          </Button>
        </div>
      </form>
    </Modal>
  );
}

export default ApprovalDecisionModal;
