import React from 'react';
import { money } from '../../data';

const monthName = (month) =>
  new Date(`${month}-01T00:00:00Z`).toLocaleString('en-NG', { month: 'short', timeZone: 'UTC' });

// Money out for each month, from the ledger. The last bar is this month.
export function ActivityChart({ months = [] }) {
  const highest = Math.max(0, ...months.map((item) => Number(item.moneyOut)));

  if (!highest) {
    return (
      <p className="mt-4 grid h-[150px] place-items-center rounded-xl bg-slate-50 text-xs text-slate-400">
        No money out yet
      </p>
    );
  }

  return (
    <ul className="mt-4 flex gap-2 sm:gap-3" aria-label="Money out by month">
      {months.map((item, index) => {
        const amount = Number(item.moneyOut);
        const label = `${monthName(item.month)}: ${money(amount)}`;
        return (
          <li key={item.month} className="flex-1 text-center" title={label} aria-label={label}>
            <div className="flex h-[130px] items-end justify-center border-b border-slate-100">
              <div
                className={`w-full max-w-8 rounded-t-md ${index === months.length - 1 ? 'bg-brand' : 'bg-gold-200'}`}
                style={{ height: amount ? `${Math.max(3, (amount / highest) * 100)}%` : 0 }}
              />
            </div>
            <span className="mt-2 block text-[10px] font-medium text-slate-400">{monthName(item.month)}</span>
          </li>
        );
      })}
    </ul>
  );
}

export default ActivityChart;
