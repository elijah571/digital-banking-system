import React, { useEffect, useRef, useState } from 'react';
import PropTypes from 'prop-types';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Pager } from '../../components/common/Pager';
import { ListFilters } from '../../components/common/ListFilters';
import { Button } from '../../components/buttons/Button';
import { StatusBadge } from '../../components/feedback/StatusBadge';
import { useLazyAdminAuditQuery } from '../../store/api';
import { hasPermission } from '../../utils/permissions';
import { localTime } from '../../utils/time';
import { named, newest, oldest, useList } from '../../utils/useList';

const SORTS = [newest('occurredAt'), oldest('occurredAt'), ['EVENT', 'Event A to Z', named((entry) => entry.action)[2]]];
const SOURCES = [['', 'All'], ['account', 'Accounts'], ['auth', 'Logins'], ['transaction', 'Transfers'], ['wallet', 'Payouts']];

/** Four services keep a log. The newest 100 entries of all of them come first, and older ones on request. */
export function AuditLogPage({ currentUser }) {
  const allowed = hasPermission(currentUser, 'audit.logs.read');
  const [entries, setEntries] = useState([]);
  const [next, setNext] = useState();
  const [state, setState] = useState('loading');
  const [source, setSource] = useState('');
  const [load] = useLazyAdminAuditQuery();

  const more = async (cursor) => {
    setState('loading');
    try {
      const page = await load({ limit: 100, ...(cursor ? { cursor } : {}) }).unwrap();
      setEntries((old) => (cursor ? [...old, ...page.entries] : page.entries));
      setNext(page.entries.length === 100 ? page.nextCursor : null);
      setState('ready');
    } catch {
      setState('failed');
    }
  };
  const started = useRef(false);
  useEffect(() => {
    if (!allowed || started.current) return;
    started.current = true;
    more();
  });

  const { rows, total, tools, pager } = useList(entries.filter((entry) => !source || entry.source?.startsWith(source)), {
    textOf: (entry) => `${entry.action} ${entry.entityType} ${entry.actor || 'System'} ${entry.entityId || ''} ${localTime(entry.occurredAt)}`,
    sorts: SORTS,
    about: source,
    size: 20,
  });

  return (
    <div className="fade-in">
      <PageHeader title="Audit log" description="A record of administrative, ledger, and security activity." />
      <ListFilters {...tools} placeholder="Event, person or id" options={SOURCES} value={source} onChange={setSource} />

      <Panel className="overflow-hidden">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 p-5">
          <div>
            <h2 className="text-sm font-bold text-ink">{total} event{total === 1 ? '' : 's'}{next ? ` in the newest ${entries.length}` : ''}</h2>
            <p className="mt-0.5 text-xs text-slate-500">The database refuses any change to these entries, and refuses to delete them.</p>
          </div>
          {next && (
            <Button variant="secondary" onClick={() => more(next)} isLoading={state === 'loading'} loadingText="Loading…">Load 100 older</Button>
          )}
        </div>

        {state === 'failed' && (
          <p role="alert" className="m-5 rounded-xl bg-rose-50 p-3 text-xs text-rose-700">
            The audit log could not be loaded. Please try again in a moment.
          </p>
        )}

        <div className="overflow-x-auto">
          <table className="w-full min-w-[700px] text-left">
            <thead>
              <tr className="border-b border-slate-100 text-[10px] font-bold uppercase tracking-wider text-slate-400">
                <th className="px-5 py-3">Event</th>
                <th className="px-4 py-3">Actor / Reference</th>
                <th className="px-4 py-3">Time</th>
                <th className="px-5 py-3">Source</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((entry) => (
                <tr key={`${entry.source}-${entry.id}`} className="border-b border-slate-50 transition last:border-0 hover:bg-slate-50/70">
                  <td className="px-5 py-4 text-xs font-semibold text-ink">
                    {entry.action} · <span className="font-normal text-slate-600">{entry.entityType}</span>
                  </td>
                  <td className="px-4 py-4 font-mono text-xs text-slate-500">
                    {entry.actor || 'System'} · {entry.entityId || '—'}
                  </td>
                  <td className="whitespace-nowrap px-4 py-4 text-[11px] text-slate-500">{localTime(entry.occurredAt)}</td>
                  <td className="px-5 py-4">
                    <StatusBadge tone="slate">{entry.source || 'SERVICE'}</StatusBadge>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        {rows.length === 0 && state !== 'failed' && (
          <p className="p-8 text-center text-xs text-slate-500">{state === 'loading' ? 'Loading…' : 'No event matches.'}</p>
        )}
        <Pager {...pager} />
      </Panel>
    </div>
  );
}

AuditLogPage.propTypes = { currentUser: PropTypes.object };

export default AuditLogPage;
