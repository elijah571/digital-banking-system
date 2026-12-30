import React from 'react';
import PropTypes from 'prop-types';
import { ChevronLeft, ChevronRight } from 'lucide-react';

const BUTTON = 'inline-flex min-h-9 items-center gap-1 rounded-lg border border-slate-200 bg-white px-3 text-xs font-semibold text-slate-700 '
  + 'transition hover:bg-slate-50 disabled:cursor-not-allowed disabled:opacity-40';

/** The page buttons under a list. Without a second page it only says how many rows there are. */
export function Pager({ page, size, total, onPage, className = 'border-t border-slate-100 px-5 py-3' }) {
  if (!total) return null;
  const pages = Math.ceil(total / size);
  return (
    <nav aria-label="Pages" className={`flex flex-wrap items-center justify-between gap-3 ${className}`}>
      <p className="text-xs text-slate-500" aria-live="polite">{page * size + 1} to {Math.min(total, (page + 1) * size)} of {total}</p>
      {pages > 1 && (
        <div className="flex items-center gap-2">
          <button type="button" className={BUTTON} disabled={page === 0} onClick={() => onPage(page - 1)}><ChevronLeft size={14} /> Previous</button>
          <span className="text-xs text-slate-500">Page {page + 1} of {pages}</span>
          <button type="button" className={BUTTON} disabled={page >= pages - 1} onClick={() => onPage(page + 1)}>Next <ChevronRight size={14} /></button>
        </div>
      )}
    </nav>
  );
}

Pager.propTypes = {
  page: PropTypes.number.isRequired,
  size: PropTypes.number.isRequired,
  total: PropTypes.number.isRequired,
  onPage: PropTypes.func.isRequired,
  className: PropTypes.string,
};

export default Pager;
