import React, { useEffect, useState } from 'react';
import { CheckCircle2, SearchCheck } from 'lucide-react';
import { useDispatch } from 'react-redux';
import { baseApi, useSettlePaymentMutation } from '../../store/api';
import { money } from '../../data';
import { forgetPayment, savedPayment } from '../../utils/lastPayment';
import { Button } from '../buttons/Button';
import { Panel } from '../common/Panel';

/**
 * When the page opens, and after a lost answer, this asks the bank about the last payment until there is a clear answer. "Never
 * received" is safe to believe: the bank closes the key, so a late request is refused.
 */
export function useLastPayment(owner, onAccepted) {
  const dispatch = useDispatch();
  const [settle] = useSettlePaymentMutation();
  const [pending, setPending] = useState(null);

  useEffect(() => { setPending(owner ? savedPayment(owner) : null); }, [owner]);

  const key = pending && !pending.answer ? pending.key : null;
  useEffect(() => {
    if (!owner || !key) return undefined;
    let gone = false;
    let timer;
    const ask = async (tries) => {
      const { data, error } = await settle({ kind: pending.kind, idempotencyKey: key });
      if (gone) return;
      if (error || data?.state === 'PROCESSING') {
        setPending((old) => old && { ...old, unreachable: Boolean(error) });
        timer = setTimeout(() => ask(tries + 1), Math.min(3000 + tries * 1500, 20000));
        return;
      }
      forgetPayment(owner);
      dispatch(baseApi.util.invalidateTags(['Account', 'Transaction', 'Withdrawal', 'Payout']));
      if (data.state === 'ACCEPTED') {
        setPending(null);
        onAccepted(pending, data);
      } else {
        setPending((old) => old && { ...old, answer: data.state });
      }
    };
    ask(0);
    return () => { gone = true; clearTimeout(timer); };
    // One round of questions for each key.
  }, [owner, key]);

  return [pending, setPending, () => setPending(null)];
}

export function LastPayment({ payment, onClose, onTransactions }) {
  const name = payment.kind === 'withdrawal' ? 'withdrawal' : 'transfer';
  const text = `${money(payment.amount)} to ${payment.recipientName}`;
  const over = Boolean(payment.answer);
  const Icon = over ? CheckCircle2 : SearchCheck;
  return (
    <Panel className="mb-5 max-w-2xl p-6">
      <div className="flex items-start gap-4">
        <div className="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-gold-50 text-gold-800"><Icon size={21} /></div>
        <div className="min-w-0" aria-live="polite">
          <h2 className="text-lg font-bold text-ink">{over ? 'No money left your account' : `Checking your last ${name}`}</h2>
          <p className="mt-1 text-sm leading-6 text-slate-600">
            {over
              ? `${payment.answer === 'REFUSED' ? 'The bank refused' : 'The bank did not get'} your ${name} of ${text}. You can send it again.`
              : `We did not get an answer for ${text}. Please do not send it again. We are asking the bank what happened.`}
          </p>
          {!over && payment.unreachable && (
            <p className="mt-2 text-sm font-medium text-amber-700">We cannot reach the bank now. We keep trying, also when you open this page again.</p>
          )}
          <div className="mt-4">
            {over ? <Button onClick={onClose}>OK</Button> : <Button variant="secondary" onClick={onTransactions}>See your transactions</Button>}
          </div>
        </div>
      </div>
    </Panel>
  );
}
