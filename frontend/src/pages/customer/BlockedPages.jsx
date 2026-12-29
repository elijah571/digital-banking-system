import React from 'react';
import { Lock, Plus, ShieldCheck, Wallet } from 'lucide-react';
import { Panel } from '../../components/common/Panel';
import { Button } from '../../components/buttons/Button';

function Message({ icon: Icon, title, children, action }) {
  return (
    <Panel className="fade-in mx-auto max-w-2xl p-8 text-center sm:p-10">
      <span className="mx-auto grid h-12 w-12 place-items-center rounded-xl bg-gold-50 text-gold-800">
        <Icon size={20} />
      </span>
      <h1 className="mt-4 text-lg font-bold text-ink">{title}</h1>
      <p className="mx-auto mt-2 max-w-md text-sm leading-6 text-slate-500">{children}</p>
      {action && <div className="mt-5">{action}</div>}
    </Panel>
  );
}

export function NoAccountPage({ setView }) {
  return (
    <Message
      icon={Wallet}
      title="Open an account first"
      action={
        <Button onClick={() => setView('account-open')}>
          <Plus size={15} /> Open account
        </Button>
      }
    >
      You need an Eli‑Pay account before you can use this page. It takes less than a minute.
    </Message>
  );
}

export function BlockedAccountPage() {
  return (
    <Message icon={Lock} title="Your account is blocked">
      No money can leave this account until our staff open it again. You can still see your balance and your transactions.
    </Message>
  );
}

// Everybody can sign in with the shared demo logins, so their papers would be open to everybody. The gateway refuses them too.
export function SharedLoginPapersPage() {
  return (
    <Message icon={ShieldCheck} title="This login is shared by everybody">
      So it cannot send identity papers. Sign up with your own email to try the identity check and the account upgrade.
    </Message>
  );
}
