import React, { useState } from 'react';
import { Menu, Bell } from 'lucide-react';
import { homeView } from '../../utils/staffHomes';
import { greeting } from '../../utils/time';
import { NoticeList } from '../notifications/NoticeList';

export function TopBar({
  setView,
  onMenu,
  adminMode,
  unreadCount = 0,
  notices = [],
  onReadNotices,
  onOpenNotice,
  currentUser,
}) {
  const [notificationsOpen, setNotificationsOpen] = useState(false);

  return (
    <header className="sticky top-0 z-20 flex h-[68px] items-center justify-between border-b border-slate-200/80 bg-canvas px-4 backdrop-blur-md sm:px-7 lg:px-9">
      <div className="flex items-center gap-3">
        <button
          onClick={onMenu}
          aria-label="Open navigation"
          className="rounded-xl border border-slate-200 bg-white p-2 text-ink xl:hidden"
        >
          <Menu size={18} />
        </button>
        <div className="hidden text-[11px] font-medium text-slate-400 sm:block">
          {adminMode ? 'OPERATIONS' : 'YOUR MONEY, IN ONE CLEAR VIEW'}
        </div>
        <div className="text-sm font-bold text-ink xl:hidden">
          {adminMode ? 'Eli Operations' : 'Eli‑Pay'}
        </div>
      </div>
      <div className="flex items-center gap-2 sm:gap-4">
        {!adminMode && (
          <div className="hidden text-right sm:block">
            <div className="text-[11px] text-slate-400">{greeting()},</div>
            <div className="text-[12px] font-semibold text-ink">
              {currentUser?.fullName?.split(' ')[0] || 'Customer'}
            </div>
          </div>
        )}
        <div className="relative">
          <button
            onClick={() => {
              setNotificationsOpen(!notificationsOpen);
            }}
            aria-expanded={notificationsOpen}
            aria-label={unreadCount ? `Notifications, ${unreadCount} new` : 'Notifications'}
            className="relative rounded-xl border border-slate-200 bg-white p-2.5 text-slate-500 transition hover:text-ink"
          >
            <Bell size={17} />
            {unreadCount > 0 && (
              <span className="absolute -right-1.5 -top-1.5 grid h-[18px] min-w-[18px] place-items-center rounded-full bg-rose-600 px-1 text-[10px] font-bold text-white">
                {unreadCount > 99 ? '99+' : unreadCount}
              </span>
            )}
          </button>
          {notificationsOpen && (
            <div className="absolute right-0 top-12 z-30 w-[min(22rem,calc(100vw-2rem))] rounded-2xl border border-slate-200 bg-white p-4 shadow-xl fade-in">
              <div className="flex items-center justify-between gap-3">
                <strong className="text-sm text-ink">Notifications</strong>
                {unreadCount > 0 && (
                  <button type="button" onClick={onReadNotices} className="text-xs font-semibold text-gold-800">Mark all as read</button>
                )}
              </div>
              <div className="max-h-[60vh] overflow-y-auto">
                <NoticeList items={notices.slice(0, 5)} onOpen={(item) => { setNotificationsOpen(false); onOpenNotice(item); }} />
              </div>
              {!adminMode && (
                <button
                  className="mt-2 text-xs font-semibold text-gold-800"
                  onClick={() => {
                    setNotificationsOpen(false);
                    setView('notifications');
                  }}
                >
                  See all notifications
                </button>
              )}
            </div>
          )}
        </div>
        <button
          onClick={() => setView(adminMode ? homeView(currentUser) : 'settings')}
          className="grid h-9 w-9 place-items-center rounded-xl border border-slate-200 bg-white text-xs font-bold text-ink shadow-sm"
          title="Profile settings"
        >
          {(currentUser?.fullName || 'E').charAt(0).toUpperCase()}
        </button>
      </div>
    </header>
  );
}

export default TopBar;
