import React, { useEffect, useState } from 'react';
import PropTypes from 'prop-types';
import { Mail } from 'lucide-react';
import { Button } from '../buttons/Button';
import { Panel } from '../common/Panel';
import { isVisitor } from '../../utils/demo';
import { localTime } from '../../utils/time';

const LINK = /\/api\/v1\/auth\/verify-email\?token=[A-Za-z0-9_-]+/;

// Nobody in the demo has a real mailbox, so the demo shows the emails here: a visitor's own, or those of the shared customer.
export function DemoInbox({ email, onConfirmed }) {
  const [emails, setEmails] = useState([]);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let stopped = false;
    const load = async () => {
      try {
        const response = await fetch(`/demo/inbox${isVisitor(email) ? `?to=${encodeURIComponent(email)}` : ''}`);
        if (response.ok && !stopped) setEmails((await response.json()).slice(0, 2));
      } catch {
        // The next try comes in a moment.
      }
    };
    load();
    const timer = setInterval(load, 3000);
    return () => {
      stopped = true;
      clearInterval(timer);
    };
  }, [email]);

  const confirm = async (link) => {
    setBusy(true);
    setError('');
    try {
      const response = await fetch(link);
      if (!response.ok) throw new Error('refused');
      onConfirmed();
    } catch {
      setError('This link did not work. Ask for a new email and try again.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <Panel className="border-gold-200 bg-gold-50/70 p-5 text-left">
      <h3 className="flex items-center gap-2 text-sm font-bold text-ink">
        <Mail size={16} className="text-gold-800" /> Demo inbox
      </h3>
      <p className="mt-1 text-[11px] leading-5 text-slate-600">
        {onConfirmed ? 'The demo sends no real emails. Yours arrive here.' : 'The newest emails. The code is in the first one.'}
      </p>
      {emails.length === 0 && <p className="mt-3 text-xs text-slate-500">Waiting for the email…</p>}
      <ul className="mt-3 space-y-2" aria-live="polite">
        {emails.map((item, index) => {
          const link = onConfirmed && index === 0 && item.text.match(LINK)?.[0];
          return (
            <li key={item.at} className="rounded-xl border border-slate-200 bg-white p-3">
              <p className="text-xs font-bold text-ink">{item.subject}</p>
              <p className="mt-0.5 text-[10px] text-slate-400">{localTime(item.at)}</p>
              {link ? (
                <Button className="mt-3 w-full" isLoading={busy} loadingText="Confirming…" onClick={() => confirm(link)}>
                  Confirm my email
                </Button>
              ) : (
                <p className="mt-2 whitespace-pre-line break-words text-xs leading-5 text-slate-700">{item.text}</p>
              )}
            </li>
          );
        })}
      </ul>
      {error && <p role="alert" className="mt-3 text-xs text-rose-700">{error}</p>}
    </Panel>
  );
}

DemoInbox.propTypes = { email: PropTypes.string, onConfirmed: PropTypes.func };

export default DemoInbox;
