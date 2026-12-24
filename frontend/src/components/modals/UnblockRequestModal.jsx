import React, { useState } from 'react';
import { ApprovalDecisionModal } from './ApprovalDecisionModal';
import { useRequestUnblockMutation } from '../../store/api';

export function UnblockRequestModal({ account, onClose, showToast }) {
  const [error, setError] = useState('');
  const [request, state] = useRequestUnblockMutation();

  const confirm = async (reason) => {
    setError('');
    try {
      await request({ accountNumber: account.accountNumber, reason }).unwrap();
      showToast?.('Sent. A second person must approve it.', 'success');
      onClose();
    } catch (failure) {
      setError(failure?.data?.detail || 'The request could not be sent. Refresh and try again.');
    }
  };

  return (
    <ApprovalDecisionModal
      decision={{
        type: 'approve',
        title: 'Ask to unblock this account',
        effect: 'The account stays blocked until another member of staff approves this on the Approvals page.',
        needsReason: true,
        reasonPlaceholder: 'How did you check that it is the customer?',
        confirmLabel: 'Send for approval',
      }}
      facts={[['Account holder', account.accountHolderName], ['Account', account.accountNumber]]}
      onClose={onClose}
      onConfirm={confirm}
      isLoading={state.isLoading}
      error={error}
    />
  );
}

export default UnblockRequestModal;
