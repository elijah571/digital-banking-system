import { useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { ArrowUpRight, Eye, Plus, ReceiptText, Send, ShieldCheck } from 'lucide-react-native';
import { c } from '../../theme';
import { AccountCard, ActivityChart, TransactionDialog, TransactionRow, useBank } from '../../ui/bank';
import { Button, Heading, Notice, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { LastPayment } from '../../ui/pending';
import { go, Screen } from '../../ui/shell';
import { money } from '../../utils/money';

// null means that the numbers are not here yet, or could not be loaded.
const amountOf = (value) => (value === null ? '—' : money(value));
const signed = (value) => (value === null ? '—' : `${value > 0 ? '+' : value < 0 ? '−' : ''}${money(Math.abs(value))}`);

export default function Overview() {
  const { accounts, activity, transactions, loading, failed } = useBank();
  const [open, setOpen] = useState(null);
  const total = loading || (failed && !accounts.length) ? null : accounts.reduce((sum, account) => sum + account.balance, 0);
  const months = activity?.months || [];
  const [lastMonth, thisMonth] = months.slice(-2);
  const moneyIn = thisMonth ? Number(thisMonth.moneyIn) : null;
  const moneyOut = thisMonth ? Number(thisMonth.moneyOut) : null;
  const net = thisMonth ? Math.round((moneyIn - moneyOut) * 100) / 100 : null;
  const before = Number(lastMonth?.moneyOut || 0);
  const change = before > 0 ? Math.round(((moneyOut - before) / before) * 100) : null;

  return (
    <Screen>
      <PageHeader title="Your money, in one clear view" description="Here’s what’s happening across your accounts.">
        <Button variant="secondary" icon={ReceiptText} title="Statement" onPress={() => go('/transactions')} />
      </PageHeader>
      {failed && <Notice style={{ marginBottom: 14 }}>Some of your numbers could not be loaded. Pull the page down to try again.</Notice>}

      <LastPayment style={{ marginBottom: 14 }} />
      <Panel dark style={{ padding: 22, marginBottom: 14 }}>
        <View style={[s.ring, { width: 220, height: 220, right: -40, top: -80 }]} />
        <View style={[s.ring, { width: 175, height: 175, right: -8, top: -50 }]} />
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}>
          <Eye size={15} color={c.slate[300]} /><T size={11.5} w={500} color={c.slate[300]}>TOTAL AVAILABLE BALANCE</T>
        </View>
        <T size={34} w={700} color={c.white} numberOfLines={1} adjustsFontSizeToFit style={{ marginTop: 8, letterSpacing: -1 }}>{amountOf(total)}</T>
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center', marginTop: 6 }}>
          <View style={{ borderRadius: 7, paddingHorizontal: 8, paddingVertical: 3, backgroundColor: net > 0 ? 'rgba(92,141,114,0.2)' : 'rgba(255,255,255,0.1)' }}>
            <T size={12} w={600} color={net > 0 ? c.green[300] : c.slate[200]}>{signed(net)}</T>
          </View>
          <T size={12} color="#A7A49B">this month</T>
        </View>
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8, marginTop: 24 }}>
          <Button style={{ flexBasis: '100%' }} icon={Send} title="Transfer" onPress={() => go('/transfers')} />
          <Button style={{ flexGrow: 1 }} variant="glass" icon={Plus} title="Add money" onPress={() => go('/add-money')} />
          <Button style={{ flexGrow: 1 }} variant="glass" icon={ArrowUpRight} title="Withdraw" onPress={() => go('/withdraw')} />
        </View>
      </Panel>

      {accounts.map((account) => <AccountCard key={account.id} account={account} />)}
      {!loading && !failed && !accounts.length && (
        <Panel style={{ padding: 20, marginBottom: 14, gap: 10 }}>
          <T size={15} w={700}>Open your first account</T>
          <T color={c.slate[500]}>You need an account before you can send or receive money.</T>
          <Button title="Open account" icon={Plus} onPress={() => go('/open-account')} />
        </Panel>
      )}

      <Panel style={s.card}>
        <Heading title="Monthly snapshot" action="View transactions" onAction={() => go('/transactions')} />
        <View style={{ gap: 10 }}>
          {[['Money in', amountOf(moneyIn), moneyIn > 0], ['Money out', amountOf(moneyOut), false], ['Net change', signed(net), net > 0]].map(([label, amount, green]) => (
            <View key={label} style={s.snapshot}>
              <View><T size={12} color={c.slate[500]}>{label}</T><T size={10.5} color={c.slate[500]}>This month</T></View>
              <T size={16} w={700} color={green ? c.green[600] : c.ink}>{amount}</T>
            </View>
          ))}
        </View>
      </Panel>

      <Panel style={s.card}>
        <Heading title="Money out" action="Last 6 months" />
        <View style={{ flexDirection: 'row', justifyContent: 'space-between', alignItems: 'flex-end' }}>
          <View><T size={11} color={c.slate[500]}>This month</T><T size={20} w={700}>{amountOf(moneyOut)}</T></View>
          {change !== null && (
            <T size={11} w={600} color={c.slate[600]} style={{ backgroundColor: c.slate[100], borderRadius: 8, paddingHorizontal: 8, paddingVertical: 4 }}>
              {change > 0 ? '↑ ' : change < 0 ? '↓ ' : ''}{Math.abs(change)}% vs last month
            </T>
          )}
        </View>
        <ActivityChart months={months} />
      </Panel>

      <Panel style={s.card}>
        <Heading title="Recent activity" action="View all" onAction={() => go('/transactions')} />
        {!transactions.length && <T color={c.slate[500]} style={{ textAlign: 'center', paddingVertical: 20 }}>Nothing here yet</T>}
        {transactions.slice(0, 4).map((tx) => <TransactionRow key={tx.key} tx={tx} onPress={() => setOpen(tx)} />)}
      </Panel>

      <View style={s.protected}>
        <Tile icon={ShieldCheck} size={38} bg={c.white} />
        <View style={{ flex: 1 }}>
          <T w={700}>Your money is protected</T>
          <T size={12} color={c.slate[600]} style={{ marginTop: 2 }}>Every transfer is secured with your PIN and real-time monitoring.</T>
        </View>
      </View>
      {open && <TransactionDialog tx={open} onClose={() => setOpen(null)} />}
    </Screen>
  );
}

const s = StyleSheet.create({
  ring: { position: 'absolute', borderRadius: 999, borderWidth: 1, borderColor: 'rgba(255,255,255,0.08)' },
  card: { padding: 18, marginBottom: 14 },
  snapshot: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', borderRadius: 12, backgroundColor: c.slate[50], paddingHorizontal: 14, paddingVertical: 11 },
  protected: { flexDirection: 'row', gap: 12, borderRadius: 16, borderWidth: 1, borderColor: c.gold[100], backgroundColor: c.gold[50], padding: 15 },
});
