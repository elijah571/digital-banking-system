import { View } from 'react-native';
import { ArrowRight, ArrowUpRight, Plus } from 'lucide-react-native';
import { useCurrentUserQuery } from '../../store/api';
import { c } from '../../theme';
import { AccountCard, useBank } from '../../ui/bank';
import { Button, Facts, Heading, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { go, Screen } from '../../ui/shell';
import { money } from '../../utils/money';

export default function Accounts() {
  const { accounts, loading } = useBank();
  const { data: user } = useCurrentUserQuery();
  const total = accounts.reduce((sum, account) => sum + account.balance, 0);
  const closed = accounts.filter((account) => account.status !== 'ACTIVE').length;
  return (
    <Screen>
      <PageHeader title="My accounts" description="Manage your accounts and see where your money lives.">
        {!loading && !accounts.length && <Button icon={Plus} title="Open account" onPress={() => go('/open-account')} />}
      </PageHeader>
      <Panel dark style={{ padding: 20, marginBottom: 14 }}>
        <T size={11.5} w={500} color={c.slate[300]}>TOTAL ACCOUNT BALANCE</T>
        <T size={28} w={700} color={c.white} style={{ marginTop: 4, letterSpacing: -0.6 }}>{loading ? '—' : money(total)}</T>
        <T size={12} color={closed ? c.rose[400] : c.green[300]} style={{ marginTop: 6 }}>
          {accounts.length} account{accounts.length === 1 ? '' : 's'} · {!accounts.length ? 'Open your first account' : closed ? 'Not active: no money can leave' : 'Active'}
        </T>
      </Panel>
      {accounts.map((account) => <AccountCard key={account.id} account={account} />)}
      <View style={{ borderRadius: 16, borderWidth: 1, borderColor: c.gold[100], backgroundColor: c.gold[50], padding: 18, marginBottom: 14, gap: 14 }}>
        <View style={{ flexDirection: 'row', gap: 12 }}>
          <Tile icon={ArrowUpRight} bg={c.white} />
          <View style={{ flex: 1 }}>
            <T size={14} w={700}>Need higher transaction limits?</T>
            <T color={c.slate[600]} style={{ marginTop: 2 }}>Upgrade your account with BVN, proof-of-address, and live face verification.</T>
          </View>
        </View>
        <Button title="Upgrade account" after={ArrowRight} onPress={() => go('/account-upgrade')} />
      </View>
      <Panel style={{ padding: 18 }}>
        <Heading title="Account details" />
        <Facts rows={[['Account holder', user?.fullName || 'Customer'], ['Bank', 'Eli‑Pay'], ['Account type', 'Personal · NGN']]} />
      </Panel>
    </Screen>
  );
}
