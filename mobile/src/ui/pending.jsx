import { useEffect } from 'react';
import { ActivityIndicator, View } from 'react-native';
import { CheckCircle2, SearchCheck } from 'lucide-react-native';
import { useDispatch, useSelector } from 'react-redux';
import { api, useSettlePaymentMutation } from '../store/api';
import { pendingAnswered, pendingClosed, pendingFound, pendingUnreachable, submitted } from '../store/flow';
import { c } from '../theme';
import { money } from '../utils/money';
import { forgetPayment, savedPayment } from '../utils/payment';
import { Button, LinkText, Notice, Panel, T, Tile } from './kit';
import { go, Screen } from './shell';

const nameOf = (payment) => (payment.kind === 'withdrawal' ? 'withdrawal' : 'transfer');

/**
 * Runs once, in the layout. When the app opens, and after a lost answer, it asks the bank about the last payment until there is a
 * clear answer. "Never received" is safe to believe: the bank closes the key, so a late request is refused.
 */
export function useLastPayment(owner) {
  const dispatch = useDispatch();
  const pending = useSelector((state) => state.flow.pending);
  const [settle] = useSettlePaymentMutation();
  const waiting = pending && !pending.answer ? pending : null;

  useEffect(() => {
    if (!owner) return undefined;
    let gone = false;
    savedPayment(owner).then((payment) => !gone && dispatch(pendingFound(payment)));
    return () => { gone = true; };
  }, [owner, dispatch]);

  const key = waiting?.key;
  useEffect(() => {
    if (!owner || !key) return undefined;
    let gone = false;
    let timer;
    const ask = async (tries) => {
      const { data, error } = await settle({ kind: waiting.kind, idempotencyKey: key });
      if (gone) return;
      if (error || data?.state === 'PROCESSING') {
        dispatch(pendingUnreachable(Boolean(error)));
        timer = setTimeout(() => ask(tries + 1), Math.min(3000 + tries * 1500, 20000));
        return;
      }
      await forgetPayment(owner);
      dispatch(api.util.invalidateTags(['Account', 'Transaction', 'Payout']));
      if (data.state === 'ACCEPTED') {
        const kind = waiting.kind === 'withdrawal' ? 'withdrawal' : data.payoutId ? 'payout' : 'transfer';
        dispatch(submitted({ ...waiting, kind, id: String(data.payoutId || data.transactionId), status: 'PROCESSING' }));
        go('/transfer-status');
      } else {
        dispatch(pendingAnswered(data.state));
      }
    };
    ask(0);
    return () => { gone = true; clearTimeout(timer); };
    // One round of questions for each key.
  }, [owner, key]);
}

/** Says what the app knows about the last payment. */
export function LastPayment({ style }) {
  const dispatch = useDispatch();
  const pending = useSelector((state) => state.flow.pending);
  if (!pending) return null;
  const text = `${money(pending.amount)} to ${pending.recipientName}`;
  if (pending.answer) {
    return (
      <Panel style={[{ padding: 20, gap: 12 }, style]}>
        <Tile icon={CheckCircle2} size={44} />
        <T accessibilityRole="header" size={18} w={700}>No money left your account</T>
        <T color={c.slate[600]}>
          {pending.answer === 'REFUSED' ? `The bank refused your ${nameOf(pending)} of ${text}.` : `The bank did not get your ${nameOf(pending)} of ${text}.`} You can send it again.
        </T>
        <Button title="OK" onPress={() => dispatch(pendingClosed())} />
      </Panel>
    );
  }
  return (
    <Panel style={[{ padding: 20, gap: 12 }, style]}>
      <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' }}>
        <Tile icon={SearchCheck} size={44} /><ActivityIndicator accessibilityLabel="Checking" color={c.gold[800]} />
      </View>
      <T accessibilityRole="header" accessibilityLiveRegion="polite" size={18} w={700}>Checking your last {nameOf(pending)}</T>
      <T color={c.slate[600]}>We did not get an answer for {text}. Please do not send it again. We are asking the bank what happened.</T>
      {pending.unreachable && <Notice kind="amber">We cannot reach the bank now. We keep trying, also when you open the app again.</Notice>}
      <LinkText title="See your transactions" onPress={() => go('/transactions')} />
    </Panel>
  );
}

/** A page with a send button. The button stays away until the app knows what happened to the last payment. */
export function afterLastPayment(Page) {
  return function PaymentPage(props) {
    const pending = useSelector((state) => state.flow.pending);
    if (pending === null) return <Page {...props} />;
    return <Screen>{pending ? <LastPayment /> : <ActivityIndicator accessibilityLabel="Opening the page" color={c.gold[800]} />}</Screen>;
  };
}
