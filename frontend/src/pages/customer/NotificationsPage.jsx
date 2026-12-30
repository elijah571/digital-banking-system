import React, { useState } from 'react';
import PropTypes from 'prop-types';
import { CheckCheck, Trash2 } from 'lucide-react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { Button } from '../../components/buttons/Button';
import { Modal } from '../../components/modals/Modal';
import { NoticeList } from '../../components/notifications/NoticeList';
import { ListFilters } from '../../components/common/ListFilters';
import { Pager } from '../../components/common/Pager';
import { newest, oldest, useList } from '../../utils/useList';

const KINDS = [['', 'All'], ['NEW', 'Not read'], ['MONEY', 'Money'], ['SECURITY', 'Security']];
const SORTS = [newest('createdAt'), oldest('createdAt')];

export function NotificationsPage({ notices, failed, onReadAll, onOpen, onDelete, onDeleteAll, currentUser }) {
  const [asking, setAsking] = useState(false);
  const [kind, setKind] = useState('');
  const items = notices?.items || [];
  const list = useList(items.filter((item) => !kind || (kind === 'NEW' ? !item.read : item.kind.startsWith(kind))), {
    textOf: (item) => `${item.title} ${item.message}`,
    sorts: SORTS,
    about: kind,
  });
  return (
    <div className="fade-in">
      <PageHeader
        title="Notifications"
        description="Everything that happens on your account."
        actions={items.length > 0 && (
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" disabled={!notices.unread} onClick={onReadAll}><CheckCheck size={15} /> Mark all as read</Button>
            <Button variant="secondary" onClick={() => setAsking(true)}><Trash2 size={14} /> Delete all</Button>
          </div>
        )}
      />
      {items.length > 0 && <div className="max-w-3xl"><ListFilters {...list.tools} placeholder="Search messages" options={KINDS} value={kind} onChange={setKind} /></div>}
      <Panel className="max-w-3xl px-5 py-2 sm:px-6">
        {failed && !notices ? (
          <p role="alert" className="py-8 text-center text-xs text-rose-700">Your notifications could not be loaded. We try again in a moment.</p>
        ) : notices && items.length > 0 && !list.total ? (
          <p className="py-8 text-center text-xs text-slate-500">No message matches.</p>
        ) : notices ? (
          <>
            <NoticeList items={list.rows} onOpen={onOpen} onDelete={onDelete} />
            <Pager {...list.pager} className="border-t border-slate-100 py-3" />
          </>
        ) : (
          <p className="py-8 text-center text-xs text-slate-500">Loading…</p>
        )}
      </Panel>
      {asking && (
        <Modal onClose={() => setAsking(false)} title="Delete all notifications?">
          <p className="text-sm leading-6 text-slate-600">They cannot come back. Your transactions and statements stay.</p>
          <div className="mt-5 flex gap-2">
            <Button variant="danger" onClick={() => { setAsking(false); onDeleteAll(); }}>Delete all</Button>
            <Button variant="secondary" onClick={() => setAsking(false)}>Keep them</Button>
          </div>
        </Modal>
      )}
      <p className="mt-4 max-w-3xl text-xs leading-5 text-slate-500">
        Money and security messages also go to <span className="break-all font-semibold text-ink">{currentUser?.email || 'your email'}</span>.
      </p>
    </div>
  );
}

NotificationsPage.propTypes = {
  notices: PropTypes.shape({ unread: PropTypes.number, items: PropTypes.array }),
  failed: PropTypes.bool,
  onReadAll: PropTypes.func.isRequired,
  onOpen: PropTypes.func.isRequired,
  onDelete: PropTypes.func.isRequired,
  onDeleteAll: PropTypes.func.isRequired,
  currentUser: PropTypes.object,
};

export default NotificationsPage;
