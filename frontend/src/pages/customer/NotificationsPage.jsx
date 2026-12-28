import React, { useEffect } from 'react';
import PropTypes from 'prop-types';
import { PageHeader } from '../../components/layout/PageHeader';
import { Panel } from '../../components/common/Panel';
import { NoticeList } from '../../components/notifications/NoticeList';

export function NotificationsPage({ notices, failed, onRead, currentUser }) {
  // The new ones keep their mark for a moment, so the person can see which are new.
  const newest = notices?.items[0]?.id;
  useEffect(() => {
    const timer = setTimeout(onRead, 2500);
    return () => clearTimeout(timer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [newest]);

  return (
    <div className="fade-in">
      <PageHeader title="Notifications" description="Everything that happens on your account." />
      <Panel className="max-w-3xl px-5 py-2 sm:px-6">
        {failed && !notices ? (
          <p role="alert" className="py-8 text-center text-xs text-rose-700">Your notifications could not be loaded. We try again in a moment.</p>
        ) : notices ? (
          <NoticeList items={notices.items} />
        ) : (
          <p className="py-8 text-center text-xs text-slate-500">Loading…</p>
        )}
      </Panel>
      <p className="mt-4 max-w-3xl text-xs leading-5 text-slate-500">
        Money and security messages also go to <span className="break-all font-semibold text-ink">{currentUser?.email || 'your email'}</span>.
      </p>
    </div>
  );
}

NotificationsPage.propTypes = {
  notices: PropTypes.shape({ unread: PropTypes.number, items: PropTypes.array }),
  failed: PropTypes.bool,
  onRead: PropTypes.func.isRequired,
  currentUser: PropTypes.object,
};

export default NotificationsPage;
