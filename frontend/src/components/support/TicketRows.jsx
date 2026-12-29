import React from 'react';
import PropTypes from 'prop-types';
import { StatusBadge } from '../feedback/StatusBadge';
import { ticketState } from '../../utils/tickets';
import { localTime } from '../../utils/time';

export function TicketRows({ tickets, selected, onSelect, staff = false }) {
  return (
    <ul className="max-h-[70vh] divide-y divide-slate-100 overflow-y-auto">
      {tickets.map((ticket) => {
        const [state, tone] = ticketState(ticket.status, staff);
        return (
          <li key={ticket.id}>
            <button
              type="button"
              onClick={() => onSelect(ticket.id)}
              aria-current={ticket.id === selected ? 'true' : undefined}
              className={`flex w-full items-start justify-between gap-3 px-5 py-4 text-left transition hover:bg-slate-50 ${ticket.id === selected ? 'bg-gold-50/60' : ''}`}
            >
              <span className="min-w-0">
                <span className="flex items-center gap-2 text-[13px] font-semibold text-ink">
                  <span className="break-words">{ticket.subject}</span>
                  {!staff && ticket.unread && <span role="img" aria-label="New answer" className="h-2 w-2 shrink-0 rounded-full bg-rose-500" />}
                </span>
                <span className="mt-1 block break-words text-[11px] text-slate-500">
                  {staff ? `${ticket.customerName}, ` : `Ticket ${ticket.id}, `}{localTime(ticket.updatedAt)}
                </span>
              </span>
              <span className="shrink-0"><StatusBadge tone={tone}>{state}</StatusBadge></span>
            </button>
          </li>
        );
      })}
    </ul>
  );
}

TicketRows.propTypes = {
  tickets: PropTypes.array.isRequired,
  selected: PropTypes.number,
  onSelect: PropTypes.func.isRequired,
  staff: PropTypes.bool,
};

export default TicketRows;
