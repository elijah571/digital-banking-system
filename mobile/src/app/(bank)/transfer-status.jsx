import { useEffect, useState } from 'react';
import { View } from 'react-native';
import { router } from 'expo-router';
import { ArrowRight, Check, Clock3, Download, X } from 'lucide-react-native';
import { useDispatch, useSelector } from 'react-redux';
import { api, errorText, useCancelWithdrawalMutation, usePayoutQuery, useTransactionQuery, useWithdrawalQuery } from '../../store/api';
import { c } from '../../theme';
import { shareReceipt } from '../../ui/bank';
import { Badge, Button, Facts, Notice, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { go, Screen } from '../../ui/shell';
import { money } from '../../utils/money';
import { localTime } from '../../utils/time';

const DONE = ['COMPLETED', 'SUCCESS', 'SUCCESSFUL'];
const FAILED = ['FAILED', 'REJECTED', 'CANCELLED', 'EXPIRED', 'REVERSED', 'FLAGGED'];
const EXPLAIN = {
  PENDING_VERIFICATION: 'We sent a code to your email. Enter it within 5 minutes, or the money goes back to your account.',
  FLAGGED: 'The code was wrong three times. The money is back in your account, and the account is blocked for your safety.',
  EXPIRED: 'The code was not entered in time. The money is back in your account.',
  PENDING_APPROVAL: 'A member of our staff must approve this payment first.',
};

export default function TransferStatus() {
  const dispatch = useDispatch();
  const sent = useSelector((state) => state.flow.result);
  const [final, setFinal] = useState(false);
  const watch = (kind) => ({ skip: sent?.kind !== kind, pollingInterval: final ? 0 : 5000, refetchOnMountOrArgChange: true });
  const { data: transaction } = useTransactionQuery(sent?.id, watch('transfer'));
  const { data: payout } = usePayoutQuery(sent?.id, watch('payout'));
  const { data: withdrawal } = useWithdrawalQuery(sent?.id, watch('withdrawal'));
  const [cancel, cancelState] = useCancelWithdrawalMutation();

  const now = payout || withdrawal || transaction;
  const status = now?.status || now?.state || sent?.status || 'PROCESSING';
  const done = DONE.includes(status);
  const failed = FAILED.includes(status);

  // The payment is over: stop asking, and load the new balance.
  useEffect(() => {
    if (!done && !failed) return;
    setFinal(true);
    dispatch(api.util.invalidateTags(['Account', 'Transaction']));
  }, [done, failed, dispatch]);

  if (!sent) {
    return <Screen><PageHeader title="Transfer status" description="There is no recent payment to show." /><Button title="Back to overview" onPress={() => go('/')} /></Screen>;
  }
  const rows = [['Recipient', sent.recipientName], ['Bank', sent.bank], ['Reference', sent.id], ['Date', localTime(now?.createdAt || sent.sentAt)]];
  const text = status.replaceAll('_', ' ');
  return (
    <Screen>
      <PageHeader title={sent.kind === 'withdrawal' ? 'Withdrawal status' : 'Transfer status'} description="This page updates by itself." />
      <Panel style={{ padding: 20 }}>
        <View style={{ alignItems: 'center' }}>
          <Tile size={64} icon={done ? Check : failed ? X : Clock3} bg={done ? c.green[50] : failed ? c.rose[50] : c.amber[50]} color={done ? c.green[600] : failed ? c.rose[600] : c.amber[700]} />
          <View style={{ marginTop: 12 }}><Badge tone={done ? 'green' : failed ? 'red' : 'amber'} text={text} /></View>
          <T accessibilityLiveRegion="polite" size={21} w={700} style={{ marginTop: 12, textAlign: 'center' }}>
            {done ? 'The transaction is complete.' : failed ? 'The transaction did not complete.' : status === 'PENDING_VERIFICATION' ? 'We need to check that it is you.' : 'The transaction is being processed.'}
          </T>
          <T color={c.slate[500]} style={{ marginTop: 6, textAlign: 'center' }}>{EXPLAIN[status] || now?.reason || now?.failureReason || (done ? 'Thank you for banking with us.' : 'You can leave this page. The payment goes on.')}</T>
          <T size={32} w={700} numberOfLines={1} adjustsFontSizeToFit style={{ marginTop: 18, marginBottom: 6, letterSpacing: -0.8 }}>{money(sent.amount)}</T>
        </View>
        <Facts rows={rows} />
        {cancelState.isError && <Notice style={{ marginTop: 8 }}>{errorText(cancelState.error, 'This withdrawal can no longer be cancelled.')}</Notice>}
        <View style={{ gap: 9, marginTop: 14 }}>
          {status === 'PENDING_VERIFICATION' && <Button title="Enter the code" after={ArrowRight} onPress={() => router.push('/verify')} />}
          {sent.kind === 'withdrawal' && status === 'PENDING_APPROVAL' && <Button variant="secondary" title="Cancel withdrawal" loading={cancelState.isLoading} loadingText="Cancelling…" onPress={() => cancel(sent.id)} />}
          {done && <Button variant="dark" icon={Download} title="Share receipt" onPress={() => shareReceipt([['Amount', money(sent.amount)], ...rows, ['Status', text]])} />}
          <Button variant={status === 'PENDING_VERIFICATION' ? 'secondary' : 'primary'} title="Back to overview" onPress={() => go('/')} />
        </View>
      </Panel>
    </Screen>
  );
}
