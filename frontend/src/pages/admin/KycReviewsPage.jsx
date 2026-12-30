import React, { useState } from 'react';
import PropTypes from 'prop-types';
import { Check, Clock3, Eye, FileText, RefreshCw, X } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Button } from '../../components/buttons/Button';
import { StatusBadge } from '../../components/feedback/StatusBadge';
import { ApprovalDecisionModal } from '../../components/modals/ApprovalDecisionModal';
import { useKycPapersQuery, useKycReviewsQuery, useReviewKycMutation } from '../../store/api';
import { hasPermission } from '../../utils/permissions';
import { isSharedLogin } from '../../utils/demo';
import { ListFilters } from '../../components/common/ListFilters';
import { Pager } from '../../components/common/Pager';
import { localTime } from '../../utils/time';
import { named, newest, oldest, useList } from '../../utils/useList';

// The customer who waits the longest comes first.
const SORTS = [oldest('submittedAt'), newest('submittedAt'), named((item) => item.customerName)];
const TYPES = [['', 'All'], ['IDENTITY', 'Identity'], ['UPGRADE', 'Upgrade']];

const PAPERS = {
  NIN_SLIP: 'NIN slip or national ID', PASSPORT: 'International passport', DRIVING_LICENSE: "Driver's licence", VOTER_CARD: "Voter's card",
  UTILITY_BILL: 'Utility bill', BANK_STATEMENT: 'Bank statement', LEASE_AGREEMENT: 'Lease agreement', GOVERNMENT_LETTER: 'Government letter',
};

export function KycReviewsPage({ showToast, currentUser }) {
  const { data = [], isLoading, isFetching, isError, error, refetch } = useKycReviewsQuery(undefined, { refetchOnMountOrArgChange: true });
  const [review, result] = useReviewKycMutation();
  const [decision, setDecision] = useState(null);
  const canReview = hasPermission(currentUser, 'kyc.review');
  const applications = data.flatMap((item) => [
    item.identityStatus === 'PENDING_REVIEW' && { ...item, type: 'IDENTITY', title: 'Identity check', paper: PAPERS[item.documentType] },
    item.upgradeStatus === 'PENDING_REVIEW' && { ...item, type: 'UPGRADE', title: 'Account upgrade', paper: PAPERS[item.addressDocumentType] },
  ].filter(Boolean));
  const [type, setType] = useState('');
  const list = useList(applications.filter((item) => !type || item.type === type), {
    textOf: (item) => `${item.customerName} ${item.email} ${item.accountNumber} ${item.title} ${item.paper || ''}`,
    sorts: SORTS,
    about: type,
  });

  const decide = async (reason) => {
    const { item, approve } = decision;
    try {
      await review({ ownerId: item.ownerId, type: item.type, approve, reason }).unwrap();
      showToast(approve ? 'Approved. The customer gets a message.' : 'Rejected. The customer gets your reason.', 'success');
      setDecision(null);
    } catch (failure) {
      showToast(failure?.data?.detail || 'The decision was not saved. Please try again.', 'error');
    }
  };

  return (
    <div className="fade-in">
      <PageHeader title="KYC review" description="Check the papers of customers, then approve or reject. The papers are deleted after your decision."
        actions={<Button variant="secondary" onClick={refetch} isLoading={isFetching} loadingText="Refreshing…"><RefreshCw size={14} /> Refresh</Button>} />
      {isSharedLogin(currentUser?.email) && !currentUser?.roles?.includes('ROLE_SUPER_ADMIN') && (
        <p className="mb-4 rounded-xl border border-gold-100 bg-gold-50/70 p-3 text-xs leading-5 text-slate-600">
          Everybody can use this demo login, so it shows only made-up customers. Only the owner sees the papers of real people.
        </p>
      )}
      {isError ? (
        <p role="alert" className="rounded-xl border border-rose-200 bg-rose-50 p-3 text-sm text-rose-800">{error?.data?.detail || 'The list could not be loaded. Please try again.'}</p>
      ) : isLoading ? (
        <Panel className="p-6 text-sm text-slate-500">Loading…</Panel>
      ) : applications.length === 0 ? (
        <Panel className="p-8 text-center"><Clock3 className="mx-auto text-slate-400" /><p className="mt-3 text-sm text-slate-500">Nobody is waiting for a check.</p></Panel>
      ) : (
        <div className="space-y-5">
          <ListFilters {...list.tools} placeholder="Name, email or account number" options={TYPES} value={type} onChange={setType} className="" />
          {!list.total && <Panel className="p-8 text-center text-sm text-slate-500">No application matches.</Panel>}
          {list.rows.map((item) => (
            <Application key={`${item.ownerId}-${item.type}`} item={item} canReview={canReview} own={item.ownerId === currentUser?.id}
              onDecide={(approve) => setDecision({ item, approve })} />
          ))}
          <Pager {...list.pager} className="" />
        </div>
      )}
      {decision && (
        <ApprovalDecisionModal
          decision={{
            type: decision.approve ? 'approve' : 'reject',
            title: `${decision.approve ? 'Approve' : 'Reject'} this ${decision.item.title.toLowerCase()}?`,
            effect: decision.approve
              ? decision.item.type === 'UPGRADE' ? 'The daily limit of all accounts of this customer goes up. The papers are deleted.' : 'The customer is verified. The papers are deleted.'
              : 'The customer reads your reason and can send new papers. These papers are deleted.',
            needsReason: !decision.approve,
            reasonPlaceholder: 'For example: the picture is not clear.',
          }}
          facts={[['Customer', decision.item.customerName], ['Email', decision.item.email], ['Paper', decision.item.paper]]}
          onClose={() => setDecision(null)} onConfirm={decide} isLoading={result.isLoading}
        />
      )}
    </div>
  );
}

function Application({ item, canReview, own, onDecide }) {
  const [open, setOpen] = useState(false);
  return (
    <Panel className="p-5 sm:p-6">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0 text-xs leading-5 text-slate-500">
          <h2 className="break-words text-base font-bold text-ink">{item.customerName}</h2>
          <p className="break-words">{item.email}, account {item.accountNumber}</p>
          <p>{item.paper}, sent {localTime(item.submittedAt)}</p>
          {item.type === 'UPGRADE' && <p>Name on the form: {item.firstName} {item.lastName}. BVN {item.maskedBvn}</p>}
        </div>
        <StatusBadge tone="amber">{item.title}</StatusBadge>
      </div>
      {!canReview || own ? (
        <p className="mt-4 rounded-lg bg-slate-50 p-3 text-xs text-slate-600">{own ? 'This is your own application. Another person must review it.' : 'You can see who is waiting, but your role cannot open the papers or decide.'}</p>
      ) : open ? (
        <>
          <Papers item={item} />
          <div className="mt-5 flex gap-2">
            <Button onClick={() => onDecide(true)}><Check size={15} /> Approve</Button>
            <Button variant="secondary" onClick={() => onDecide(false)}><X size={15} /> Reject</Button>
          </div>
        </>
      ) : (
        <Button variant="secondary" className="mt-4" onClick={() => setOpen(true)}><Eye size={15} /> Open the papers</Button>
      )}
    </Panel>
  );
}

function Papers({ item }) {
  const { data, isError, error } = useKycPapersQuery({ ownerId: item.ownerId, type: item.type });
  if (isError) return <p role="alert" className="mt-4 text-sm text-rose-700">{error?.data?.detail || 'The papers could not be opened.'}</p>;
  if (!data) return <p className="mt-4 text-sm text-slate-500">Opening the papers…</p>;
  return (
    <div className="mt-5 border-t border-slate-100 pt-5">
      {data.residentialAddress && <p className="mb-4 break-words text-sm text-ink"><span className="text-slate-500">Address: </span>{data.residentialAddress}</p>}
      <div className="grid gap-5 md:grid-cols-2">
        <div>
          <p className="mb-2 flex items-center gap-2 text-xs font-semibold text-ink"><FileText size={14} /> Picture of the paper</p>
          <img src={data.documentImage} alt="The paper that the customer sent" className="max-h-96 w-full rounded-lg border border-slate-200 bg-slate-50 object-contain" />
        </div>
        <div>
          <p className="mb-2 text-xs font-semibold text-ink">Face video</p>
          <video controls playsInline src={data.faceVideo} className="max-h-96 w-full rounded-lg bg-black" />
        </div>
      </div>
    </div>
  );
}

KycReviewsPage.propTypes = { showToast: PropTypes.func.isRequired, currentUser: PropTypes.object };

export default KycReviewsPage;
