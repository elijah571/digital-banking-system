import React from 'react';
import { DEMO_PASSWORD, DEMO_PIN, DEMO_USERS } from '../../utils/demo';

// One click signs in as a made-up person.
export function DemoLogins({ onPick, disabled }) {
  return (
    <section aria-label="Demo logins" className="mt-6 rounded-2xl border border-gold-200 bg-gold-50/70 p-4">
      <h3 className="text-sm font-bold text-ink">Try it: sign in as…</h3>
      <ul className="mt-3 grid gap-2">
        {DEMO_USERS.map((user) => (
          <li key={user.email}>
            <button
              type="button"
              disabled={disabled}
              onClick={() => onPick({ email: user.email, password: DEMO_PASSWORD })}
              className="flex w-full flex-wrap items-baseline justify-between gap-x-3 rounded-xl border border-slate-200 bg-white px-3 py-2.5 text-left transition hover:border-gold-800 disabled:opacity-50"
            >
              <span className="text-xs font-bold text-ink">{user.name}</span>
              <span className="text-[11px] text-slate-500">{user.about}</span>
            </button>
          </li>
        ))}
      </ul>
      <p className="mt-3 text-[11px] leading-5 text-slate-600">
        The customer’s transfer PIN is <b>{DEMO_PIN}</b>. Other visitors use these logins too.
      </p>
    </section>
  );
}

export default DemoLogins;
