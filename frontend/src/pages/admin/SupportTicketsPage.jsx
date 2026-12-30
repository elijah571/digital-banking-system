import React, { useState } from 'react';
import PropTypes from 'prop-types';
import { MessageSquare } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { ListPanel } from '../../components/common/ListPanel';
import { Panel } from '../../components/common/Panel';
import { Button } from '../../components/buttons/Button';
import { TicketRows } from '../../components/support/TicketRows';
import { TicketTalk } from '../../components/support/TicketTalk';
import { useAnswerTicketMutation, useCloseStaffTicketMutation, useStaffTicketQuery, useStaffTicketsQuery, useTakeTicketMutation } from '../../store/api';
import { hasPermission } from '../../utils/permissions';
import { ListFilters } from '../../components/common/ListFilters';
import { isSharedLogin } from '../../utils/demo';
import { newest, oldest, useList } from '../../utils/useList';

const LIVE = { pollingInterval: 10000, skipPollingIfUnfocused: true, refetchOnMountOrArgChange: true };
const TABS = [['WAITING', 'Waiting for us', 'No customer is waiting'], ['ANSWERED', 'Answered', 'No answered tickets'], ['CLOSED', 'Closed', 'No closed tickets']];

const SORTS = [newest('updatedAt'), oldest('updatedAt')];
// The customer who waits the longest comes first.
const WAITING_SORTS = [oldest('updatedAt'), newest('updatedAt')];

export function SupportTicketsPage({ showToast, currentUser }) {
  const [status, setStatus] = useState('WAITING');
  const [open, setOpen] = useState(null);
  const tickets = useStaffTicketsQuery(status, LIVE);
  return (
    <div className="fade-in">
      <PageHeader title="Support tickets" description="Customers write here. Your answer goes to their app and their email." />
      {isSharedLogin(currentUser?.email) && !currentUser?.roles?.includes('ROLE_SUPER_ADMIN') && (
        <p className="mb-4 rounded-xl border border-gold-100 bg-gold-50/70 p-3 text-xs leading-5 text-slate-600">
          Everybody can use this demo login, so it shows only the tickets of the made-up customers. Only the owner reads the tickets of real people.
        </p>
      )}
      <div role="group" aria-label="Which tickets" className="mb-4 flex flex-wrap gap-2">
        {TABS.map(([key, label]) => (
          <button key={key} type="button" aria-pressed={status === key} onClick={() => { setStatus(key); setOpen(null); }}
            className={`min-h-9 rounded-xl px-4 text-xs font-semibold transition ${status === key ? 'bg-ink text-white' : 'border border-slate-200 bg-white text-slate-600 hover:bg-slate-50'}`}>
            {label}
          </button>
        ))}
      </div>
      <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,0.8fr)_minmax(0,1.2fr)]">
        <div className={open ? 'hidden lg:block' : ''}>
          <TicketList key={status} status={status} tickets={tickets} open={open} onOpen={setOpen} />
        </div>
        {open ? (
          <CustomerTicket key={open} id={open} currentUser={currentUser} onBack={() => setOpen(null)} showToast={showToast} />
        ) : (
          <Panel className="hidden p-8 text-center text-sm text-slate-500 lg:block">Choose a ticket to read it.</Panel>
        )}
      </div>
    </div>
  );
}

function TicketList({ status, tickets, open, onOpen }) {
  const all = tickets.currentData || [];
  const [, title, empty] = TABS.find(([key]) => key === status);
  const { rows, tools, pager } = useList(all, {
    textOf: (ticket) => `${ticket.subject} ${ticket.id} ${ticket.customerName} ${ticket.customerEmail} ${ticket.category} ${ticket.assignedName || ''}`,
    sorts: status === 'WAITING' ? WAITING_SORTS : SORTS,
  });
  return (
    <>
      <ListFilters {...tools} placeholder="Subject, customer or number" className="mb-3" />
      <ListPanel title={title} icon={MessageSquare} query={{ ...tickets, isLoading: tickets.isFetching && !tickets.currentData }}
        rows={rows} pager={pager} empty={all.length ? 'No ticket matches' : empty}>
        <TicketRows staff tickets={rows} selected={open} onSelect={onOpen} />
      </ListPanel>
    </>
  );
}

TicketList.propTypes = {
  status: PropTypes.string.isRequired, tickets: PropTypes.object.isRequired, open: PropTypes.number, onOpen: PropTypes.func.isRequired,
};

function CustomerTicket({ id, currentUser, onBack, showToast }) {
  const query = useStaffTicketQuery(id, LIVE);
  const [answer, answering] = useAnswerTicketMutation();
  const [take, taking] = useTakeTicketMutation();
  const [close, closing] = useCloseStaffTicketMutation();
  const canReply = hasPermission(currentUser, 'support.reply');
  const run = (action, done) => action(id).unwrap().then(() => showToast(done, 'success'))
    .catch((failure) => showToast(failure?.data?.detail || 'This did not work. Please try again.', 'error'));
  return (
    <TicketTalk
      staff
      query={query}
      canWrite={canReply}
      onBack={onBack}
      onSend={(message) => answer({ id, message }).unwrap().then(() => showToast('Your answer was sent.', 'success'))}
      sending={answering.isLoading}
      showToast={showToast}
      actions={canReply ? (ticket) => (
        <>
          {ticket.assignedName !== currentUser?.fullName && (
            <Button variant="secondary" isLoading={taking.isLoading} onClick={() => run(take, 'You handle this ticket now.')}>I will handle this</Button>
          )}
          {ticket.status !== 'CLOSED' && (
            <Button variant="secondary" isLoading={closing.isLoading} onClick={() => run(close, 'The ticket is closed.')}>Close ticket</Button>
          )}
        </>
      ) : undefined}
    />
  );
}

SupportTicketsPage.propTypes = { showToast: PropTypes.func.isRequired, currentUser: PropTypes.object };

export default SupportTicketsPage;
