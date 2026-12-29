import React, { useEffect, useRef, useState } from 'react';
import PropTypes from 'prop-types';
import { ArrowLeft, Send } from 'lucide-react';
import { Button } from '../buttons/Button';
import { Field } from '../common/Field';
import { Panel } from '../common/Panel';
import { StatusBadge } from '../feedback/StatusBadge';
import { categoryLabel, ticketState } from '../../utils/tickets';
import { localTime } from '../../utils/time';

/** One ticket: the messages, and a box to answer. The customer and the staff use the same one. */
export function TicketTalk({ query, staff = false, canWrite = true, onBack, onSend, sending, actions, showToast }) {
  const [text, setText] = useState('');
  const { ticket, messages = [] } = query.data || {};
  const end = useRef(null);
  const count = messages.length;
  useEffect(() => {
    const list = end.current;
    if (list) list.scrollTop = list.scrollHeight;
  }, [count]);

  const send = async (event) => {
    event.preventDefault();
    if (!text.trim() || sending) return;
    try {
      await onSend(text.trim());
      setText('');
    } catch (failure) {
      showToast(failure?.data?.detail || 'Your message was not sent. Please try again.', 'error');
    }
  };

  if (!ticket) {
    return (
      <Panel className="p-6 text-sm text-slate-500">
        {query.isError ? <p role="alert" className="text-rose-700">{query.error?.data?.detail || 'This ticket could not be loaded.'}</p> : 'Loading…'}
        <button type="button" onClick={onBack} className="mt-3 block text-xs font-semibold text-gold-800">Back to the list</button>
      </Panel>
    );
  }
  const [state, tone] = ticketState(ticket.status, staff);
  return (
    <Panel className="flex flex-col overflow-hidden">
      <div className="border-b border-slate-100 p-5">
        <button type="button" onClick={onBack} className="mb-3 inline-flex items-center gap-1 text-xs font-semibold text-gold-800 lg:hidden">
          <ArrowLeft size={14} /> All tickets
        </button>
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 className="break-words text-base font-bold text-ink">{ticket.subject}</h2>
            <p className="mt-1 break-words text-xs leading-5 text-slate-500">
              Ticket {ticket.id}, {categoryLabel(ticket.category).toLowerCase()}, {localTime(ticket.createdAt)}
              {staff && <><br />{ticket.customerName}, {ticket.customerEmail}</>}
              {staff && ticket.assignedName && <><br />Handled by {ticket.assignedName}</>}
            </p>
          </div>
          <StatusBadge tone={tone}>{state}</StatusBadge>
        </div>
        {actions && <div className="mt-4 flex flex-wrap gap-2">{actions(ticket)}</div>}
      </div>

      <ol ref={end} aria-label="Messages" className="max-h-[52vh] space-y-3 overflow-y-auto bg-slate-50 p-5">
        {messages.map((message) => {
          if (message.author === 'SYSTEM') {
            return <li key={message.id} className="text-center text-[11px] text-slate-500">{message.body}, {localTime(message.createdAt)}</li>;
          }
          const mine = (message.author === 'STAFF') === staff;
          return (
            <li key={message.id} className={`flex ${mine ? 'justify-end' : 'justify-start'}`}>
              <div className={`max-w-[85%] rounded-2xl px-4 py-3 ${mine ? 'bg-ink text-white' : 'border border-slate-200 bg-white text-ink'}`}>
                <p className={`text-[11px] font-semibold ${mine ? 'text-slate-300' : 'text-slate-500'}`}>
                  {message.author === 'STAFF' ? (staff ? message.authorName : 'Eli‑Pay support') : staff ? message.authorName : 'You'}
                </p>
                <p className="mt-1 whitespace-pre-wrap break-words text-[13px] leading-5">{message.body}</p>
                <p className={`mt-1 text-[10px] ${mine ? 'text-slate-400' : 'text-slate-500'}`}>{localTime(message.createdAt)}</p>
              </div>
            </li>
          );
        })}
      </ol>

      {canWrite && (
        <form onSubmit={send} className="border-t border-slate-100 p-5">
          <Field
            label={staff ? 'Your answer' : ticket.status === 'CLOSED' ? 'Write again to open this ticket' : 'Your message'}
            as="textarea"
            maxLength={4000}
            value={text}
            onChange={(event) => setText(event.target.value)}
            placeholder={staff ? 'The customer gets this in the app and by email.' : 'Never write your PIN, password or a code here.'}
            disabled={sending}
          />
          <Button type="submit" className="mt-3" disabled={!text.trim()} isLoading={sending} loadingText="Sending…">
            <Send size={14} /> {staff ? 'Send answer' : 'Send message'}
          </Button>
        </form>
      )}
    </Panel>
  );
}

TicketTalk.propTypes = {
  query: PropTypes.object.isRequired,
  staff: PropTypes.bool,
  canWrite: PropTypes.bool,
  onBack: PropTypes.func.isRequired,
  onSend: PropTypes.func,
  sending: PropTypes.bool,
  actions: PropTypes.func,
  showToast: PropTypes.func.isRequired,
};

export default TicketTalk;
