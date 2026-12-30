import { useMemo, useState } from 'react';
import { ActivityIndicator, Pressable, Share, View } from 'react-native';
import { ArrowDownLeft, ArrowRight, ArrowUpRight, BadgeCheck, Download, Fingerprint, Landmark, Lock, Mail, Send } from 'lucide-react-native';
import { DEMO } from '../config';
import { useAccountActivityQuery, useDemoInboxQuery, useDemoPeopleQuery, useMyAccountsQuery, useTransactionHistoryQuery } from '../store/api';
import { c } from '../theme';
import { buildHistory } from '../utils/activity';
import { money } from '../utils/money';
import { shareReceiptPdf } from '../utils/statement';
import { localTime } from '../utils/time';
import { go, Screen } from './shell';
import { Badge, Button, Dialog, Facts, Field, LinkText, Notice, Panel, T, Tile } from './kit';

/** The customer's accounts and one list of everything that happened on them. */
export function useBank() {
  const accountsQuery = useMyAccountsQuery();
  const accounts = useMemo(
    () => (accountsQuery.data || []).map((account) => ({
      id: String(account.id),
      number: account.accountNumber,
      name: account.accountType === 'CURRENT' ? 'Everyday account' : 'Savings account',
      lastFour: account.accountNumber.slice(-4),
      type: account.accountType,
      balance: Number(account.balance || 0),
      status: account.status,
    })),
    [accountsQuery.data]
  );
  const numbers = useMemo(() => accounts.map((account) => account.number), [accounts]);
  const skip = !numbers.length;
  const { data: transfers, isError: transfersFailed } = useTransactionHistoryQuery(numbers, { skip });
  const { data: activity, isError: activityFailed } = useAccountActivityQuery(undefined, { skip });
  const transactions = useMemo(() => buildHistory(transfers, activity?.movements, numbers), [transfers, activity, numbers]);
  // The visitor of the demo knows nobody, so the app offers Bola's account.
  const { data: people } = useDemoPeopleQuery(undefined, { skip: !DEMO });
  const demoRecipient = numbers.includes(people?.bola) ? undefined : people?.bola;
  return {
    accounts, activity, transactions, demoRecipient,
    loading: accountsQuery.isLoading,
    failed: accountsQuery.isError || transfersFailed || activityFailed,
  };
}

/** A page that moves money. Without an account, or with a blocked one, it says so instead of showing a form that cannot work. */
export function moneyPage(Page) {
  return function MoneyPage(props) {
    const { data: accounts } = useMyAccountsQuery();
    if (!accounts || accounts.some((account) => account.status === 'ACTIVE')) return <Page {...props} />;
    const none = !accounts.length;
    return (
      <Screen>
        <Panel style={{ padding: 28, alignItems: 'center' }}>
          <Tile icon={none ? Landmark : Lock} size={48} />
          <T accessibilityRole="header" size={18} w={700} style={{ marginTop: 14, textAlign: 'center' }}>{none ? 'Open an account first' : 'Your account is blocked'}</T>
          <T color={c.slate[500]} style={{ marginTop: 6, marginBottom: 18, textAlign: 'center' }}>
            {none ? 'You need an Eli‑Pay account before you can use this page. It takes less than a minute.' : 'No money can leave this account until our staff open it again. You can still see your balance and your transactions.'}
          </T>
          {none && <Button title="Open account" after={ArrowRight} onPress={() => go('/open-account')} />}
        </Panel>
      </Screen>
    );
  };
}

export const accountOptions = (accounts) =>
  accounts.map((account) => ({ value: account.id, label: `${account.name} · •••• ${account.lastFour} · ${money(account.balance)}` }));

export function AccountCard({ account }) {
  return (
    <Panel style={{ marginBottom: 14 }}>
      <View style={{ flexDirection: 'row', alignItems: 'center', gap: 12, padding: 18 }}>
        <Tile icon={Landmark} />
        <View style={{ flex: 1 }}>
          <T size={14} w={700}>{account.name}</T>
          <T size={12} color={c.slate[500]}>{account.type} · •••• {account.lastFour}</T>
        </View>
        <Badge text={account.status} />
      </View>
      <View style={{ borderTopWidth: 1, borderColor: c.slate[100], paddingHorizontal: 18, paddingVertical: 14 }}>
        <T size={10.5} w={600} color={c.slate[500]} style={{ letterSpacing: 1.2 }}>AVAILABLE BALANCE</T>
        <T size={22} w={700} style={{ marginTop: 3, letterSpacing: -0.4 }}>{money(account.balance)}</T>
      </View>
      <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', borderTopWidth: 1, borderColor: c.slate[100], backgroundColor: c.slate[50], paddingHorizontal: 18, paddingVertical: 12 }}>
        <Pressable accessibilityRole="button" onPress={() => go('/transfers')} hitSlop={8} style={{ flexDirection: 'row', gap: 6, alignItems: 'center' }}>
          <Send size={14} color={c.gold[800]} /><T size={13} w={600} color={c.gold[800]}>Transfer</T>
        </Pressable>
        <T size={12} color={c.slate[500]}>Acc: <T size={12} w={600} color={c.slate[600]} selectable>{account.number}</T></T>
      </View>
    </Panel>
  );
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sept', 'Oct', 'Nov', 'Dec'];
const monthName = (month) => MONTHS[Number(month.slice(5, 7)) - 1];

/** Money out for each month, from the ledger. The last bar is this month. */
export function ActivityChart({ months }) {
  const highest = Math.max(0, ...months.map((item) => Number(item.moneyOut)));
  if (!highest) {
    return <View style={{ height: 130, marginTop: 16, borderRadius: 12, backgroundColor: c.slate[50], alignItems: 'center', justifyContent: 'center' }}><T color={c.slate[500]}>No money out yet</T></View>;
  }
  return (
    <View style={{ flexDirection: 'row', gap: 10, marginTop: 16 }}>
      {months.map((item, index) => {
        const amount = Number(item.moneyOut);
        return (
          <View key={item.month} accessible accessibilityLabel={`${monthName(item.month)}: ${money(amount)}`} style={{ flex: 1, alignItems: 'center' }}>
            <View style={{ height: 120, width: '100%', justifyContent: 'flex-end', alignItems: 'center', borderBottomWidth: 1, borderColor: c.slate[200] }}>
              <View style={{ width: '100%', maxWidth: 32, height: amount ? Math.max(3, (amount / highest) * 118) : 0, borderTopLeftRadius: 6, borderTopRightRadius: 6, backgroundColor: index === months.length - 1 ? c.brand : c.gold[200] }} />
            </View>
            <T size={11} w={500} color={c.slate[500]} style={{ marginTop: 6 }}>{monthName(item.month)}</T>
          </View>
        );
      })}
    </View>
  );
}

// These transfers did not go through, and the money is back in the account.
const RETURNED = ['FLAGGED', 'EXPIRED', 'REFUNDED'];

export function TransactionRow({ tx, onPress, showStatus }) {
  const credit = tx.amount > 0;
  return (
    <Pressable accessibilityRole={onPress ? 'button' : undefined} disabled={!onPress} onPress={onPress}
      style={({ pressed }) => ({ flexDirection: 'row', alignItems: 'center', gap: 12, paddingVertical: 11, opacity: pressed ? 0.6 : 1 })}>
      <Tile size={38} icon={credit ? ArrowDownLeft : ArrowUpRight} bg={credit ? c.green[50] : c.slate[100]} color={credit ? c.green[600] : c.slate[600]} />
      <View style={{ flex: 1 }}>
        <T size={13} w={600} numberOfLines={1}>{tx.title}</T>
        <T size={11} color={c.slate[500]} style={{ marginTop: 1 }}>{tx.subtitle}{RETURNED.includes(tx.status) ? ' · money returned' : ''}</T>
      </View>
      <View style={{ alignItems: 'flex-end', gap: 4 }}>
        <T size={13} w={700} color={credit ? c.green[600] : c.ink}>{credit ? '+' : '−'}{money(Math.abs(tx.amount))}</T>
        {showStatus && tx.status !== 'COMPLETED' && <Badge text={tx.status} />}
      </View>
    </Pressable>
  );
}

export const bankOptions = (banks) => banks.map((bank) => ({ value: bank.code, label: bank.name }));

/** What useAccountCheck found, under the account number. */
export function AccountCheck({ check, name }) {
  if (name) return <Notice kind="success" icon={BadgeCheck}>{`Account verified · ${name}`}</Notice>;
  if (check.loading) {
    return (
      <View accessibilityLiveRegion="polite" style={{ flexDirection: 'row', gap: 9, alignItems: 'center' }}>
        <ActivityIndicator size="small" color={c.gold[800]} /><T color={c.slate[600]}>Checking who has this account…</T>
      </View>
    );
  }
  if (!check.error) return null;
  return <Notice><T color={c.rose[700]}>{check.error}</T><LinkText title="Check again" color={c.rose[700]} style={{ marginTop: 6 }} onPress={check.retry} /></Notice>;
}

/** The receipt as a PDF file, or as a message for WhatsApp or SMS. */
export function ReceiptButtons({ amount, rows, reference, variant = 'secondary', style }) {
  const [state, setState] = useState('');
  const pdf = async () => {
    setState('busy');
    try {
      await shareReceiptPdf(amount, rows, reference);
      setState('');
    } catch {
      setState('failed');
    }
  };
  return (
    <View style={[{ gap: 9 }, style]}>
      <Button variant={variant} icon={Download} title="Receipt as PDF" loading={state === 'busy'} loadingText="Preparing…" onPress={pdf} />
      <Button variant="secondary" icon={Send} title="Receipt as text" onPress={() => shareReceipt([['Amount', amount], ...rows])} />
      {state === 'failed' && <Notice>The receipt could not be made. Please try again.</Notice>}
    </View>
  );
}

const shareReceipt = (rows) =>
  Share.share({ title: 'Eli-Pay receipt', message: ['ELI-PAY RECEIPT', ...rows.map(([name, value]) => `${name}: ${value}`), ...(DEMO ? ['Demo project: no real money.'] : [])].join('\n') }).catch(() => {});

export function TransactionDialog({ tx, onClose }) {
  const amount = `${tx.amount > 0 ? '+' : '−'}${money(Math.abs(tx.amount))}`;
  const rows = [['Reference', tx.id], ['Type', tx.type], ['Status', tx.status.replaceAll('_', ' ')], ['Date & time', tx.subtitle]];
  return (
    <Dialog onClose={onClose}>
      <T size={11} w={700} color={c.gold[800]} style={{ letterSpacing: 0.8 }}>TRANSACTION DETAILS</T>
      <T size={18} w={700} style={{ marginTop: 5, marginBottom: 8, paddingRight: 24 }}>{tx.title}</T>
      <Badge text={tx.status} />
      <T size={26} w={700} color={tx.amount > 0 ? c.green[600] : c.ink} style={{ marginTop: 14, marginBottom: 8 }}>{amount}</T>
      <Facts rows={rows} />
      <ReceiptButtons style={{ marginTop: 12 }} amount={amount} rows={[['Payment', tx.title], ...rows]} reference={tx.id} />
    </Dialog>
  );
}

const digits = (text, length) => text.replace(/\D/g, '').slice(0, length);

export function PinDialog({ title = 'Enter your transaction PIN', subtitle = 'Authorize this transfer securely.', confirm = 'Confirm transfer', loading, error, onConfirm, onClose, children }) {
  const [pin, setPin] = useState('');
  const send = () => {
    if (pin.length !== 4 || loading) return;
    setPin('');
    onConfirm(pin);
  };
  return (
    <Dialog onClose={onClose} locked={loading}>
      <View style={{ alignItems: 'center' }}>
        <Tile icon={Fingerprint} size={48} />
        <T size={18} w={700} style={{ marginTop: 14, textAlign: 'center' }}>{title}</T>
        <T color={c.slate[500]} style={{ marginTop: 3, textAlign: 'center' }}>{subtitle}</T>
      </View>
      {children}
      <Field accessibilityLabel="4-digit transaction PIN" style={{ marginTop: 18 }} autoFocus value={pin} onChangeText={(text) => setPin(digits(text, 4))} onSubmitEditing={send}
        keyboardType="number-pad" secureTextEntry maxLength={4} editable={!loading} placeholder="••••" autoComplete="off" textContentType="none"
        inputStyle={{ textAlign: 'center', fontSize: 24, letterSpacing: 12 }} />
      {error && <T accessibilityRole="alert" w={500} color={c.rose[700]} style={{ marginTop: 10, textAlign: 'center' }}>{error}</T>}
      <Button style={{ marginTop: 14 }} title={confirm} after={ArrowRight} disabled={pin.length !== 4} loading={loading} loadingText="Please wait…" onPress={send} />
      {!loading && <LinkText title="Cancel" color={c.slate[500]} onPress={onClose} style={{ alignSelf: 'center', marginTop: 14 }} />}
    </Dialog>
  );
}

/** Nobody has the mailbox of the shared customer, so the demo shows those emails here. */
export function DemoInbox() {
  const { data } = useDemoInboxQuery(undefined, { pollingInterval: 3000, refetchOnMountOrArgChange: true });
  const emails = (Array.isArray(data) ? data : []).slice(0, 2);
  return (
    <Panel style={{ padding: 18, marginTop: 14, backgroundColor: c.gold[50], borderColor: c.gold[200] }}>
      <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}><Mail size={17} color={c.gold[800]} /><T size={14} w={700}>Demo inbox</T></View>
      <T size={12} color={c.slate[600]} style={{ marginTop: 4 }}>The newest emails. The code is in the first one.</T>
      {!emails.length && <T color={c.slate[500]} style={{ marginTop: 10 }}>Waiting for the email…</T>}
      {emails.map((item) => (
        <View key={item.at} style={{ marginTop: 10, borderRadius: 12, borderWidth: 1, borderColor: c.slate[200], backgroundColor: c.white, padding: 12 }}>
          <T w={700}>{item.subject}</T>
          <T size={11} color={c.slate[500]}>{localTime(item.at)}</T>
          <T selectable color={c.slate[700]} style={{ marginTop: 6 }}>{item.text}</T>
        </View>
      ))}
    </Panel>
  );
}
