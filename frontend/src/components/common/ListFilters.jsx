import React from 'react';
import { Search } from 'lucide-react';

/** The search box, the ways to sort, and the buttons that filter. Spread {@code tools} of useList or useServerList into it. */
export function ListFilters({ text, onText, placeholder = 'Search', sorts = [], sort, onSort, options = [], value, onChange, className = 'mb-4' }) {
  return (
    <div className={`${className} flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between`}>
      <div className="flex w-full flex-wrap gap-2 lg:max-w-md">
        <label className="relative block min-w-[190px] flex-1">
          <span className="sr-only">Search</span>
          <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
          <input type="search" value={text} onChange={(event) => onText(event.target.value)} className="form-control pl-9" placeholder={placeholder} />
        </label>
        {sorts.length > 1 && (
          <label className="block">
            <span className="sr-only">Sort by</span>
            <select value={sort} onChange={(event) => onSort(event.target.value)} className="form-control">
              {sorts.map(([key, label]) => <option key={key} value={key}>{label}</option>)}
            </select>
          </label>
        )}
      </div>
      {options.length > 0 && (
        <div className="flex flex-wrap gap-2" role="group" aria-label="Filter">
          {options.map(([option, label]) => (
            <button key={option} type="button" aria-pressed={value === option} onClick={() => onChange(option)}
              className={`min-h-10 rounded-xl px-3.5 text-xs font-semibold transition ${
                value === option ? 'bg-ink text-white' : 'border border-slate-200 bg-white text-slate-600 hover:bg-slate-50'
              }`}>
              {label}
            </button>
          ))}
        </div>
      )}
    </div>
  );
}

export default ListFilters;
