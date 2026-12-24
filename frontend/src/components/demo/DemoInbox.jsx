import React, { useEffect, useState } from 'react';
import { Mail } from 'lucide-react';
import { Panel } from '../common/Panel';
import { localTime } from '../../utils/time';

// The demo customer has no real mailbox, so the demo shows the emails here.
export function DemoInbox() {
  const [emails, setEmails] = useState([]);

  useEffect(() => {
    let stopped = false;
    const load = async () => {
      try {
        const response = await fetch('/demo/inbox');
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
  }, []);

  return (
    <Panel className="border-gold-200 bg-gold-50/70 p-5">
      <h3 className="flex items-center gap-2 text-sm font-bold text-ink">
        <Mail size={16} className="text-gold-800" /> Demo inbox
      </h3>
      <p className="mt-1 text-[11px] leading-5 text-slate-600">The customer’s newest emails. The code is in the first one.</p>
      {emails.length === 0 && <p className="mt-3 text-xs text-slate-500">Waiting for the email…</p>}
      <ul className="mt-3 space-y-2" aria-live="polite">
        {emails.map((email) => (
          <li key={email.at} className="rounded-xl border border-slate-200 bg-white p-3">
            <p className="text-xs font-bold text-ink">{email.subject}</p>
            <p className="mt-0.5 text-[10px] text-slate-400">{localTime(email.at)}</p>
            <p className="mt-2 whitespace-pre-line break-words text-xs leading-5 text-slate-700">{email.text}</p>
          </li>
        ))}
      </ul>
    </Panel>
  );
}

export default DemoInbox;
