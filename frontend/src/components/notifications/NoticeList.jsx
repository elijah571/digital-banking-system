import React from 'react';
import PropTypes from 'prop-types';
import { ArrowDownLeft, ArrowUpRight, Bell, ShieldAlert } from 'lucide-react';
import { localTime } from '../../utils/time';

const LOOKS = {
  MONEY_IN: [ArrowDownLeft, 'bg-green-50 text-green-700'],
  MONEY_OUT: [ArrowUpRight, 'bg-slate-100 text-slate-600'],
  SECURITY: [ShieldAlert, 'bg-rose-50 text-rose-700'],
  ACCOUNT: [Bell, 'bg-gold-50 text-gold-800'],
};

export function NoticeList({ items }) {
  if (!items.length) {
    return <p className="py-8 text-center text-xs text-slate-500">Nothing here yet. We tell you here when something happens on your account.</p>;
  }
  return (
    <ul className="divide-y divide-slate-100">
      {items.map((item) => {
        const [Icon, look] = LOOKS[item.kind] || LOOKS.ACCOUNT;
        return (
          <li key={item.id} className="flex items-start gap-3 py-3.5">
            <span className={`grid h-9 w-9 shrink-0 place-items-center rounded-xl ${look}`}>
              <Icon size={16} />
            </span>
            <div className="min-w-0 flex-1">
              <p className="text-[13px] font-semibold text-ink">{item.title}</p>
              <p className="mt-0.5 break-words text-xs leading-5 text-slate-600">{item.message}</p>
              <p className="mt-1 text-[11px] text-slate-400">{localTime(item.createdAt)}</p>
            </div>
            {!item.read && <span role="img" aria-label="New" className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-rose-500" />}
          </li>
        );
      })}
    </ul>
  );
}

NoticeList.propTypes = { items: PropTypes.array.isRequired };

export default NoticeList;
