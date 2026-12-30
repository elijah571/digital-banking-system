import React from 'react';
import PropTypes from 'prop-types';
import { BadgeCheck, LoaderCircle } from 'lucide-react';

/** What useAccountCheck found, under the account number. */
export function AccountCheck({ check, name }) {
  if (name) {
    return (
      <div role="status" className="flex items-center gap-2 rounded-xl border border-green-100 bg-green-50 px-3.5 py-3 text-xs font-semibold text-green-800 fade-in">
        <BadgeCheck size={16} className="shrink-0 text-green-700" />
        <span className="break-words">Account verified · {name}</span>
      </div>
    );
  }
  if (check.loading) {
    return (
      <p role="status" className="flex items-center gap-2 rounded-xl bg-slate-50 px-3.5 py-3 text-xs text-slate-600">
        <LoaderCircle size={15} className="animate-spin" /> Checking who has this account…
      </p>
    );
  }
  if (!check.error) return null;
  return (
    <div role="alert" className="flex flex-wrap items-center justify-between gap-2 rounded-xl bg-rose-50 p-3 text-xs text-rose-700">
      <span className="min-w-0 flex-1">{check.error}</span>
      <button type="button" className="min-h-8 font-semibold underline" onClick={check.retry}>Check again</button>
    </div>
  );
}

AccountCheck.propTypes = { check: PropTypes.object.isRequired, name: PropTypes.string };

export default AccountCheck;
