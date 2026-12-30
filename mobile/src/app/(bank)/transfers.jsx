import { useState } from 'react';
import { View } from 'react-native';
import { router } from 'expo-router';
import { ArrowRight, BadgeCheck, Clock3, ShieldCheck } from 'lucide-react-native';
import { useDispatch, useSelector } from 'react-redux';
import { errorText, useBanksQuery, useNameEnquiryMutation, useTransferLimitsQuery } from '../../store/api';
import { editTransfer } from '../../store/flow';
import { c } from '../../theme';
import { accountOptions, moneyPage, useBank } from '../../ui/bank';
import { Button, Checks, Facts, Field, LinkText, Notice, PageHeader, Panel, Select, T } from '../../ui/kit';
import { afterLastPayment } from '../../ui/pending';
import { Screen } from '../../ui/shell';
import { BANK_PAYOUT_MIN, INTERNAL_TRANSFER_MIN } from '../../utils/limits';
import { exceedsBalance, isValidAmount, money, toMinorUnits } from '../../utils/money';

const STEPS = ['Recipient', 'Amount', 'Review'];

function Transfers() {
  const dispatch = useDispatch();
  const transfer = useSelector((state) => state.flow.transfer);
  const { accounts, demoRecipient } = useBank();
  const { data: banks = [] } = useBanksQuery();
  const [enquire, { isLoading: checking }] = useNameEnquiryMutation();
  const [error, setError] = useState('');

  const edit = (changes) => dispatch(editTransfer(changes));
  // Another recipient must be checked again.
  const editRecipient = (changes) => {
    setError('');
    edit({ ...changes, recipientName: '', nameEnquiryRef: '' });
  };

  const internal = transfer.type === 'Internal transfer';
  const source = accounts.find((account) => account.id === transfer.accountId) || accounts[0];
  const { currentData: limits } = useTransferLimitsQuery(source?.number, { skip: !source, refetchOnMountOrArgChange: true });
  const used = Number(limits?.dailyLimit) > 0 ? Math.min(100, (Number(limits.usedToday) / Number(limits.dailyLimit)) * 100) : 0;
  const minimum = internal ? INTERNAL_TRANSFER_MIN : BANK_PAYOUT_MIN;

  const verify = async () => {
    setError('');
    const asked = transfer.accountNumber;
    try {
      const answer = await enquire({ bankCode: internal ? banks.find((bank) => bank.own)?.code : transfer.bankCode, accountNumber: asked }).unwrap();
      edit({ recipientName: answer.accountName, nameEnquiryRef: answer.nameEnquiryRef });
    } catch (failure) {
      setError(errorText(failure, 'Could not verify recipient account. Check details.'));
    }
  };

  // Hints only. The bank decides.
  const amountError = !transfer.amount
    ? ''
    : !isValidAmount(transfer.amount)
      ? 'Enter a valid amount.'
      : toMinorUnits(transfer.amount) < minimum * 100
        ? `The minimum is ${money(minimum)}.`
        : source && exceedsBalance(transfer.amount, source.balance)
          ? 'The amount is greater than your available balance.'
          : '';

  return (
    <Screen>
      <PageHeader title="Send money" description="Move money to another Eli‑Pay customer or to an external bank account." />
      <Panel style={{ padding: 18, gap: 16 }}>
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 7 }}>
          {STEPS.map((step, index) => {
            const now = index === (transfer.recipientName ? 1 : 0);
            return (
              <View key={step} style={{ flexDirection: 'row', alignItems: 'center', gap: 7 }}>
                <View style={{ width: 28, height: 28, borderRadius: 14, alignItems: 'center', justifyContent: 'center', backgroundColor: now ? c.brand : c.slate[100] }}><T size={12} w={700} color={now ? c.ink : c.slate[500]}>{index + 1}</T></View>
                <T size={12.5} w={600} color={now ? c.ink : c.slate[500]}>{step}</T>
                {index < 2 && <View style={{ width: 10, height: 1, backgroundColor: c.slate[200] }} />}
              </View>
            );
          })}
        </View>

        {demoRecipient && (
          <Notice kind="gold">
            <T color={c.slate[700]}><T w={700}>Demo:</T> pay another customer, Bola. An unusual amount, such as ₦700,000, asks for an email code. For another bank, choose Simulated Bank Alpha and any 10 digits that do not end in 0 or 9.</T>
            <LinkText title="Use Bola’s account number" style={{ marginTop: 6 }} onPress={() => editRecipient({ type: 'Internal transfer', accountNumber: demoRecipient, bank: '', bankCode: '' })} />
          </Notice>
        )}

        <Select label="Transfer type" value={transfer.type} onChange={(type) => editRecipient({ type, ...(type === 'Internal transfer' ? { bank: '', bankCode: '' } : {}) })}
          options={[{ value: 'Bank transfer', label: 'To another bank' }, { value: 'Internal transfer', label: 'To Eli‑Pay' }]} />
        {!internal && (
          <Select label="Destination bank" required placeholder="Select a bank" value={transfer.bankCode} options={banks.filter((bank) => !bank.own).map((bank) => ({ value: bank.code, label: bank.name }))}
            onChange={(code) => editRecipient({ bankCode: code, bank: banks.find((bank) => bank.code === code)?.name || '' })} />
        )}
        <Field label="Account number" required placeholder="Enter 10-digit account number" keyboardType="number-pad" maxLength={10} editable={!checking}
          value={transfer.accountNumber} onChangeText={(text) => editRecipient({ accountNumber: text.replace(/\D/g, '') })} />
        {transfer.recipientName
          ? <Notice kind="success" icon={BadgeCheck}>{`Account verified · ${transfer.recipientName}`}</Notice>
          : <Button variant="secondary" title="Verify account" loading={checking} loadingText="Verifying…" onPress={verify} disabled={transfer.accountNumber.length !== 10 || (!internal && !transfer.bankCode)} />}
        <Notice>{error}</Notice>
        <Select label="From account" required value={source?.id} options={accountOptions(accounts)} onChange={(accountId) => edit({ accountId })} />
        <Field label="Amount (NGN)" required placeholder="0.00" keyboardType="decimal-pad" value={transfer.amount} onChangeText={(amount) => edit({ amount })}
          error={amountError} hint={`Minimum transfer amount: ${money(minimum)}`} />
        <Field label="Description (optional)" placeholder="What is this transfer for?" maxLength={120} value={transfer.note} onChangeText={(note) => edit({ note })} />
        <Button title="Continue to review" after={ArrowRight} disabled={!source || !transfer.recipientName || !transfer.amount || Boolean(amountError)} onPress={() => router.push('/transfer-review')} />
      </Panel>

      <Panel style={{ padding: 18, marginTop: 14 }}>
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}><Clock3 size={17} color={c.gold[800]} /><T size={15} w={700}>Bank transfer limits</T></View>
        <Facts rows={[['Daily limit', limits ? money(limits.dailyLimit) : '—'], ['Used today', limits ? money(limits.usedToday) : '—']]} />
        <View style={{ height: 6, borderRadius: 3, backgroundColor: c.slate[100], overflow: 'hidden' }}><View style={{ height: 6, width: `${used}%`, backgroundColor: c.brand }} /></View>
        <T size={12} color={c.slate[500]} style={{ marginTop: 10 }}>For transfers to other banks and withdrawals from this account.</T>
      </Panel>
      <Panel style={{ padding: 18, marginTop: 14 }}>
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}><ShieldCheck size={17} color={c.green[600]} /><T size={15} w={700}>Safe transfers</T></View>
        <Checks items={['The recipient’s name is checked before you send', 'Your PIN protects every transfer', 'Unusual transfers need a code from your email']} />
        <T size={12} color={c.slate[500]} style={{ marginTop: 14 }}>Always confirm the recipient’s name before you send. Eli‑Pay will never ask you to share your PIN or one-time code.</T>
      </Panel>
    </Screen>
  );
}

export default moneyPage(afterLastPayment(Transfers));
