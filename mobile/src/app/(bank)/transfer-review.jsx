import { useState } from 'react';
import { View } from 'react-native';
import { router } from 'expo-router';
import { ArrowLeft, ArrowRight, LockKeyhole } from 'lucide-react-native';
import { useDispatch, useSelector } from 'react-redux';
import { errorText, useCurrentUserQuery, useTransferMutation } from '../../store/api';
import { pendingFound, submitted } from '../../store/flow';
import { c } from '../../theme';
import { PinDialog, useBank } from '../../ui/bank';
import { Badge, Button, Facts, Notice, PageHeader, Panel, T } from '../../ui/kit';
import { afterLastPayment } from '../../ui/pending';
import { go, Screen } from '../../ui/shell';
import { money, toAmountString } from '../../utils/money';
import { pay } from '../../utils/payment';

function TransferReview() {
  const dispatch = useDispatch();
  const transfer = useSelector((state) => state.flow.transfer);
  const { data: user } = useCurrentUserQuery();
  const { accounts } = useBank();
  const [asking, setAsking] = useState(false);
  const [error, setError] = useState('');
  const [send, { isLoading }] = useTransferMutation();
  const source = accounts.find((account) => account.id === transfer.accountId) || accounts[0];

  const confirm = async (pin) => {
    setError('');
    const about = {
      kind: 'transfer', amount: Number(toAmountString(transfer.amount)), recipientName: transfer.recipientName,
      bank: transfer.bank || 'Eli‑Pay', note: transfer.note.trim(),
    };
    try {
      const result = await pay(user.id, send, {
        senderAccountNumber: source.number,
        receiverAccountNumber: transfer.accountNumber,
        amount: toAmountString(transfer.amount),
        description: transfer.note.trim() || `Transfer to ${transfer.recipientName}`,
        type: 'TRANSFER',
        pin,
        ...(transfer.type === 'Bank transfer' ? { bankCode: transfer.bankCode } : {}),
        nameEnquiryRef: transfer.nameEnquiryRef,
      }, about);
      setAsking(false);
      go('/transfer-status');
      dispatch(submitted({
        ...about,
        kind: result.payoutId ? 'payout' : 'transfer',
        id: String(result.payoutId || result.transactionId || result.id),
        status: result.status || 'PROCESSING',
        sentAt: new Date().toISOString(),
      }));
    } catch (failure) {
      if (failure.unanswered) dispatch(pendingFound(failure.unanswered));
      else setError(errorText(failure, 'Transfer could not be submitted. Please check your PIN and try again.'));
    }
  };

  return (
    <Screen>
      <PageHeader title="Review transfer" description="Check the details carefully before authorizing your payment.">
        <Button variant="secondary" icon={ArrowLeft} title="Edit details" onPress={() => router.back()} />
      </PageHeader>
      <Panel style={{ padding: 18 }}>
        <View style={{ borderRadius: 16, borderWidth: 1, borderColor: c.slate[200], backgroundColor: c.slate[50], padding: 20, alignItems: 'center' }}>
          <T size={11} w={700} color={c.slate[500]} style={{ letterSpacing: 1.3 }}>YOU’RE SENDING</T>
          <T size={32} w={700} numberOfLines={1} adjustsFontSizeToFit style={{ marginTop: 6, letterSpacing: -0.8 }}>{money(toAmountString(transfer.amount))}</T>
          <T color={c.slate[500]} style={{ marginTop: 2 }}>{transfer.note || 'Personal transfer'}</T>
        </View>
        <View style={{ marginVertical: 8 }}>
          <Facts rows={[
            ['Recipient', transfer.recipientName || '—'],
            ['Bank', transfer.bank || 'Eli‑Pay'],
            ['Account number', transfer.accountNumber || '—'],
            ['From account', source ? `${source.name} · •••• ${source.lastFour}` : '—'],
            ['Transfer fee', '₦0.00'],
          ]} />
        </View>
        <Notice kind="amber">You’ll be asked to enter your transaction PIN to authorize this transfer.</Notice>
        <Button style={{ marginTop: 14 }} title="Confirm and enter PIN" after={ArrowRight} disabled={!source || !transfer.nameEnquiryRef} onPress={() => { setError(''); setAsking(true); }} />
      </Panel>
      <Panel style={{ padding: 18, marginTop: 14 }}>
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}><LockKeyhole size={17} color={c.gold[800]} /><T size={15} w={700}>Security check</T></View>
        <T color={c.slate[500]} style={{ marginTop: 8, marginBottom: 10 }}>This transfer is protected by your encrypted PIN and real-time fraud monitoring.</T>
        <Badge tone="green" text="Protected" />
      </Panel>
      {asking && <PinDialog loading={isLoading} error={error} onConfirm={confirm} onClose={() => setAsking(false)} />}
    </Screen>
  );
}

export default afterLastPayment(TransferReview);
