import React from 'react';
import { Search } from 'lucide-react';

export function ListFilters({ text, onText, placeholder, options = [], value, onChange }) {
  return (
    <div className="mb-4 flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
      <label className="relative block w-full max-w-sm">
        <span className="sr-only">Search</span>
        <Search size={15} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
        <input value={text} onChange={(event) => onText(event.target.value)} className="form-control pl-9" placeholder={placeholder} />
      </label>
      {options.length > 0 && (
        <div className="flex flex-wrap gap-2" role="group" aria-label="Filter by status">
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
