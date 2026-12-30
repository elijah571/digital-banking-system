import React, { useState } from 'react';
import { ArrowRight, ChevronDown, CircleHelp, MessageSquare, Plus, ShieldCheck } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { ListPanel } from '../../components/common/ListPanel';
import { Panel } from '../../components/common/Panel';
import { Field } from '../../components/common/Field';
import { Button } from '../../components/buttons/Button';
import { TicketRows } from '../../components/support/TicketRows';
import { TicketTalk } from '../../components/support/TicketTalk';
import { useCloseTicketMutation, useOpenTicketMutation, useTicketQuery, useTicketsQuery, useWriteTicketMutation } from '../../store/api';
import { ListFilters } from '../../components/common/ListFilters';
import { CATEGORIES } from '../../utils/tickets';
import { newest, oldest, useList } from '../../utils/useList';

const SORTS = [newest('updatedAt'), oldest('updatedAt')];

const LIVE = { pollingInterval: 10000, skipPollingIfUnfocused: true, refetchOnMountOrArgChange: true };

/** @param ticketId the open ticket, "new" for the form, or null for only the list */
export function SupportPage({ setView, showToast, ticketId, setTicketId }) {
  const tickets = useTicketsQuery(undefined, LIVE);
  const [openTicket, opening] = useOpenTicketMutation();
  const all = tickets.data || [];
  const { rows, tools, pager } = useList(all, { textOf: (row) => `${row.subject} ${row.id} ${row.status}`, sorts: SORTS });
  const send = async (event) => {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    try {
      const talk = await openTicket({
        category: fields.get('category'), subject: fields.get('subject').trim(), message: fields.get('message').trim(),
      }).unwrap();
      showToast('We got your message. We will answer you here.', 'success');
      setTicketId(talk.ticket.id);
    } catch (failure) {
      showToast(failure?.data?.detail || 'Your message was not sent. Please try again.', 'error');
    }
  };

  return (
    <div className="fade-in">
      <PageHeader
        title="Help centre"
        description="Write to our support team, report a problem, or find a quick answer."
        actions={<Button onClick={() => setTicketId('new')}><Plus size={15} /> New ticket</Button>}
      />

      <div className="mb-6 grid items-start gap-5 lg:grid-cols-[minmax(0,0.8fr)_minmax(0,1.2fr)]">
        <div className={ticketId ? 'hidden lg:block' : ''}>
          {all.length > 0 && <ListFilters {...tools} placeholder="Subject or number" className="mb-3" />}
          <ListPanel title="Your tickets" icon={MessageSquare} query={tickets} rows={rows} pager={pager} empty={all.length ? 'No ticket matches' : 'You have no tickets yet'} action="New ticket" onAction={() => setTicketId('new')}>
            <TicketRows tickets={rows} selected={ticketId === 'new' ? undefined : ticketId} onSelect={setTicketId} />
          </ListPanel>
        </div>
        {ticketId === 'new' ? (
          <Panel className="p-5 sm:p-6">
            <h2 className="text-base font-bold text-ink">What do you need help with?</h2>
            <form onSubmit={send} className="mt-4 space-y-4">
              <Field label="About" as="select" name="category" defaultValue="TRANSFER" disabled={opening.isLoading}>
                {CATEGORIES.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
              </Field>
              <Field label="Subject" name="subject" maxLength={120} pattern=".*\S.*" placeholder="For example: my transfer did not arrive" disabled={opening.isLoading} required />
              <Field label="Message" as="textarea" name="message" maxLength={4000} placeholder="Tell us what happened, when, and the amount." hint="Never write your PIN, password or a code here. Our staff never ask for them." disabled={opening.isLoading} required />
              <div className="flex flex-wrap gap-2">
                <Button type="submit" isLoading={opening.isLoading} loadingText="Sending…">Send ticket</Button>
                <Button variant="secondary" onClick={() => setTicketId(null)} disabled={opening.isLoading}>Cancel</Button>
              </div>
            </form>
          </Panel>
        ) : ticketId ? (
          <OwnTicket key={ticketId} id={ticketId} onBack={() => setTicketId(null)} showToast={showToast} />
        ) : (
          <Panel className="hidden p-8 text-center text-sm leading-6 text-slate-500 lg:block">Choose a ticket to read it, or open a new one.</Panel>
        )}
      </div>

      <div className="grid gap-4 md:grid-cols-2">
        <Panel className="p-5">
          <span className="grid h-10 w-10 place-items-center rounded-xl bg-gold-50 text-gold-800">
            <CircleHelp size={18} />
          </span>
          <h2 className="mt-4 text-sm font-bold text-ink">Transfer status</h2>
          <p className="mt-1 text-xs leading-5 text-slate-500">
            Check your transaction history for the latest clearing status and receipt downloads.
          </p>
          <Button
            variant="secondary"
            className="mt-4"
            onClick={() => setView('transactions')}
          >
            Open transactions <ArrowRight size={14} />
          </Button>
        </Panel>

        <Panel className="p-5">
          <span className="grid h-10 w-10 place-items-center rounded-xl bg-gold-50 text-gold-800">
            <ShieldCheck size={18} />
          </span>
          <h2 className="mt-4 text-sm font-bold text-ink">Account security</h2>
          <p className="mt-1 text-xs leading-5 text-slate-500">
            Update your account password or change your 4-digit transaction PIN anytime.
          </p>
          <Button
            variant="secondary"
            className="mt-4"
            onClick={() => setView('security')}
          >
            Open security settings <ArrowRight size={14} />
          </Button>
        </Panel>
      </div>

      <Panel className="mt-5 p-5 sm:p-7">
        <h2 className="text-sm font-bold text-ink">Frequently asked questions</h2>
        <div className="mt-3 divide-y divide-slate-100">
          {[
            [
              'How long do transfers take to settle?',
              'Internal transfers between Eli‑Pay accounts arrive in a few seconds. External bank transfers via NIP typically clear within seconds, but may occasionally take longer depending on the destination bank clearing switch.',
            ],
            [
              'How do I change my transaction PIN?',
              'Open Settings, then Security & PIN, click "Email me a code", and submit the 6-digit OTP code along with your account password and new 4-digit PIN.',
            ],
            [
              'Where can I download my account statement?',
              'Navigate to Transactions and click "Download statement". Choose PDF, to read, print or send, or CSV, for Excel and Google Sheets. It has the date, description, amount and balance of every movement.',
            ],
            [
              'How do I upgrade my account limits?',
              'Go to Upgrade Account and provide your 11-digit BVN, address proof, and complete a live selfie verification to unlock Tier 3 limits.',
            ],
          ].map(([question, answer]) => (
            <details key={question} className="group py-4">
              <summary className="flex cursor-pointer list-none items-center justify-between text-xs font-semibold text-ink">
                {question}
                <ChevronDown
                  size={15}
                  className="transition group-open:rotate-180 text-slate-400"
                />
              </summary>
              <p className="mt-2 max-w-2xl text-xs leading-5 text-slate-500">
                {answer}
              </p>
            </details>
          ))}
        </div>
      </Panel>
    </div>
  );
}

function OwnTicket({ id, onBack, showToast }) {
  const query = useTicketQuery(id, LIVE);
  const [write, writing] = useWriteTicketMutation();
  const [close, closing] = useCloseTicketMutation();
  return (
    <TicketTalk
      query={query}
      onBack={onBack}
      onSend={(message) => write({ id, message }).unwrap()}
      sending={writing.isLoading}
      showToast={showToast}
      actions={(ticket) => ticket.status !== 'CLOSED' && (
        <Button variant="secondary" isLoading={closing.isLoading} loadingText="Closing…"
          onClick={() => close(id).unwrap().catch((failure) => showToast(failure?.data?.detail || 'The ticket was not closed.', 'error'))}>
          My problem is solved
        </Button>
      )}
    />
  );
}

export default SupportPage;
