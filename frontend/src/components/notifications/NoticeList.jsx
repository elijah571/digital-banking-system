import React from 'react';
import PropTypes from 'prop-types';
import { ArrowDownLeft, ArrowUpRight, Bell, MessageSquare, ShieldAlert, Trash2 } from 'lucide-react';
import { localTime } from '../../utils/time';

const LOOKS = {
  MONEY_IN: [ArrowDownLeft, 'bg-green-50 text-green-700'],
  MONEY_OUT: [ArrowUpRight, 'bg-slate-100 text-slate-600'],
  SECURITY: [ShieldAlert, 'bg-rose-50 text-rose-700'],
  ACCOUNT: [Bell, 'bg-gold-50 text-gold-800'],
  SUPPORT: [MessageSquare, 'bg-gold-50 text-gold-800'],
};

/** With {@code onDelete}, each notice also has a delete button. */
export function NoticeList({ items, onOpen, onDelete }) {
  if (!items.length) {
    return <p className="py-8 text-center text-xs text-slate-500">Nothing here yet. We tell you here when something happens on your account.</p>;
  }
  return (
    <ul className="divide-y divide-slate-100">
      {items.map((item) => {
        const [Icon, look] = LOOKS[item.kind] || LOOKS.ACCOUNT;
        return (
          <li key={item.id} className="flex items-start gap-1">
            <button type="button" onClick={() => onOpen(item)} className="flex min-w-0 flex-1 items-start gap-3 rounded-xl py-3.5 pr-2 text-left transition hover:bg-slate-50">
            <span className={`grid h-9 w-9 shrink-0 place-items-center rounded-xl ${look}`}>
              <Icon size={16} />
            </span>
            <span className="block min-w-0 flex-1">
              <span className={`block text-[13px] text-ink ${item.read ? 'font-medium' : 'font-bold'}`}>{item.title}</span>
              <span className="mt-0.5 line-clamp-2 break-words text-xs leading-5 text-slate-600">{item.message}</span>
              <span className="mt-1 block text-[11px] text-slate-500">{localTime(item.createdAt)}</span>
            </span>
            {!item.read && <span role="img" aria-label="New" className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-rose-500" />}
            </button>
            {onDelete && (
              <button type="button" onClick={() => onDelete(item)} aria-label={`Delete: ${item.title}`} className="mt-2.5 rounded-lg p-2.5 text-slate-400 transition hover:bg-rose-50 hover:text-rose-700">
                <Trash2 size={15} />
              </button>
            )}
          </li>
        );
      })}
    </ul>
  );
}

NoticeList.propTypes = { items: PropTypes.array.isRequired, onOpen: PropTypes.func.isRequired, onDelete: PropTypes.func };

export default NoticeList;
