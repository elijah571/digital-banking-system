import { useState } from 'react';
import { View } from 'react-native';
import { ArrowRight, BadgeCheck, Clock3 } from 'lucide-react-native';
import { useDispatch, useSelector } from 'react-redux';
import { DEMO, DEMO_OWN_ACCOUNT } from '../../config';
import { errorText, useBanksQuery, useCreateWithdrawalMutation, useCurrentUserQuery, useNameEnquiryMutation } from '../../store/api';
import { editWithdrawal, pendingFound, submitted } from '../../store/flow';
import { c } from '../../theme';
import { accountOptions, moneyPage, PinDialog, useBank } from '../../ui/bank';
import { Button, Checks, Field, LinkText, Notice, PageHeader, Panel, Select, T } from '../../ui/kit';
import { afterLastPayment } from '../../ui/pending';
import { go, Screen } from '../../ui/shell';
import { BANK_PAYOUT_MIN } from '../../utils/limits';
import { exceedsBalance, isValidAmount, money, toAmountString, toMinorUnits } from '../../utils/money';
import { pay } from '../../utils/payment';

function Withdraw() {
  const dispatch = useDispatch();
  const form = useSelector((state) => state.flow.withdrawal);
  const { accounts } = useBank();
  const { data: user } = useCurrentUserQuery();
  const { data: allBanks = [] } = useBanksQuery();
  const banks = allBanks.filter((bank) => !bank.own);
  const [enquire, { isLoading: checking }] = useNameEnquiryMutation();
  const [send, { isLoading }] = useCreateWithdrawalMutation();
  const [asking, setAsking] = useState(false);
  const [error, setError] = useState('');
  const [pinError, setPinError] = useState('');

  const edit = (changes) => dispatch(editWithdrawal(changes));
  const editBank = (changes) => {
    setError('');
    edit({ ...changes, recipientName: '', nameEnquiryRef: '' });
  };
  const source = accounts.find((account) => account.id === form.accountId) || accounts[0];

  const verify = async () => {
    setError('');
    try {
      const answer = await enquire({ bankCode: form.bankCode, accountNumber: form.accountNumber }).unwrap();
      edit({ recipientName: answer.accountName, nameEnquiryRef: answer.nameEnquiryRef });
    } catch (failure) {
      setError(errorText(failure, 'Could not verify recipient bank account.'));
    }
  };

  const confirm = async (pin) => {
    setPinError('');
    try {
      const result = await pay(user.id, send, {
        accountNumber: source.number,
        amount: toAmountString(form.amount),
        bankCode: form.bankCode,
        destinationAccountNumber: form.accountNumber,
        nameEnquiryRef: form.nameEnquiryRef,
        narration: 'Customer withdrawal',
        pin,
      }, { kind: 'withdrawal', amount: Number(toAmountString(form.amount)), recipientName: form.recipientName, bank: form.bank });
      setAsking(false);
      go('/transfer-status');
      dispatch(submitted({ kind: 'withdrawal', sentAt: new Date().toISOString(), id: String(result.payoutId), status: result.status, amount: Number(toAmountString(form.amount)), recipientName: form.recipientName, bank: form.bank }));
    } catch (failure) {
      if (failure.unanswered) dispatch(pendingFound(failure.unanswered));
      else setPinError(errorText(failure, 'Withdrawal could not be submitted.'));
    }
  };

  const amountError = !form.amount
    ? ''
    : !isValidAmount(form.amount)
      ? 'Enter a valid amount.'
      : toMinorUnits(form.amount) < BANK_PAYOUT_MIN * 100
        ? `The minimum is ${money(BANK_PAYOUT_MIN)}.`
        : source && exceedsBalance(form.amount, source.balance)
          ? 'The amount is greater than your available balance.'
          : '';

  return (
    <Screen>
      <PageHeader title="Withdraw to bank" description="Send money from your Eli‑Pay account to an external verified bank account." />
      <Panel style={{ padding: 18, gap: 16 }}>
        {DEMO && (
          <Notice kind="gold">
            <T color={c.slate[700]}><T w={700}>Demo:</T> a withdrawal can go only to a bank account in your own name. We made one for you.</T>
            <LinkText title="Use my demo bank account" style={{ marginTop: 6 }} onPress={() => editBank(DEMO_OWN_ACCOUNT)} />
          </Notice>
        )}
        <Select label="From account" required value={source?.id} options={accountOptions(accounts)} onChange={(accountId) => edit({ accountId })} />
        <Select label="Destination bank" required placeholder="Select destination bank" value={form.bankCode} options={banks.map((bank) => ({ value: bank.code, label: bank.name }))}
          onChange={(code) => editBank({ bankCode: code, bank: banks.find((bank) => bank.code === code)?.name || '' })} />
        <Field label="Account number" required placeholder="Enter 10-digit account number" keyboardType="number-pad" maxLength={10} editable={!checking}
          value={form.accountNumber} onChangeText={(text) => editBank({ accountNumber: text.replace(/\D/g, '') })} />
        {form.recipientName
          ? <Notice kind="success" icon={BadgeCheck}>{`Verified account name: ${form.recipientName}`}</Notice>
          : <Button variant="secondary" title="Verify account" loading={checking} loadingText="Verifying…" disabled={form.accountNumber.length !== 10 || !form.bankCode} onPress={verify} />}
        <Notice>{error}</Notice>
        <Field label="Amount (NGN)" required placeholder="0.00" keyboardType="decimal-pad" value={form.amount} onChangeText={(amount) => edit({ amount })} error={amountError} hint={`Minimum withdrawal amount: ${money(BANK_PAYOUT_MIN)}`} />
        <Button title="Review withdrawal" after={ArrowRight} disabled={!source || !form.recipientName || !form.amount || Boolean(amountError)} onPress={() => { setPinError(''); setAsking(true); }} />
      </Panel>
      <Panel style={{ padding: 18, marginTop: 14 }}>
        <T size={15} w={700}>Before you withdraw</T>
        <Checks items={['The bank account must be in your own name. To pay someone else, use Transfers', 'You’ll authorize the request with your 4-digit PIN', 'Large payouts are checked by our staff first']} />
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center', marginTop: 16 }}><Clock3 size={15} color={c.gold[800]} /><T size={12} color={c.slate[500]}>Most withdrawals arrive within minutes.</T></View>
      </Panel>
      {asking && (
        <PinDialog title="Review withdrawal" subtitle="Confirm this payout with your PIN." confirm="Submit withdrawal" loading={isLoading} error={pinError} onConfirm={confirm} onClose={() => setAsking(false)}>
          <View style={{ borderRadius: 12, backgroundColor: c.slate[50], borderWidth: 1, borderColor: c.slate[100], padding: 14, marginTop: 16 }}>
            <T size={24} w={700}>{money(toAmountString(form.amount))}</T>
            <T w={600} color={c.slate[700]} style={{ marginTop: 6 }}>{form.bank} · •••• {form.accountNumber.slice(-4)}</T>
            <T color={c.slate[500]}>{form.recipientName}</T>
          </View>
        </PinDialog>
      )}
    </Screen>
  );
}

export default moneyPage(afterLastPayment(Withdraw));
