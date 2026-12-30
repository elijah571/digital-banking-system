import React from 'react';
import { Panel } from './Panel';
import { Pager } from './Pager';
import { EmptyState } from '../feedback/EmptyState';

/** A titled list that always says if it is loading, failed or empty. With {@code pager}, it has page buttons. */
export function ListPanel({ title, subtitle, icon, query, rows, empty, action, onAction, pager, children }) {
  return (
    <Panel className="overflow-hidden">
      <div className="flex items-center justify-between gap-3 border-b border-slate-100 px-5 py-4">
        <div>
          <h2 className="text-sm font-bold text-ink">{title}</h2>
          {subtitle && <p className="mt-0.5 text-xs text-slate-500">{subtitle}</p>}
        </div>
        {action && (
          <button type="button" onClick={onAction} className="shrink-0 text-xs font-semibold text-gold-800 hover:text-gold-900">
            {action}
          </button>
        )}
      </div>
      {query?.isError ? (
        <p role="alert" className="p-5 text-sm text-rose-700">
          {query.error?.data?.detail || 'This list could not be loaded. Refresh and try again.'}
        </p>
      ) : query?.isLoading ? (
        <p className="p-5 text-sm text-slate-500">Loading…</p>
      ) : rows.length === 0 ? (
        <EmptyState icon={icon} title={empty} />
      ) : (
        <>
          {children}
          {pager && <Pager {...pager} />}
        </>
      )}
    </Panel>
  );
}

export default ListPanel;
