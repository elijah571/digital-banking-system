import { View } from 'react-native';
import { ArrowRight, Bell } from 'lucide-react-native';
import { useCurrentUserQuery } from '../../store/api';
import { c } from '../../theme';
import { Badge, Button, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { go, Screen } from '../../ui/shell';

export default function Notifications() {
  const { data: user } = useCurrentUserQuery();
  return (
    <Screen>
      <PageHeader title="Email updates" description="Banking alerts and security messages go to your verified email address." />
      <Panel style={{ padding: 20 }}>
        <View style={{ flexDirection: 'row', gap: 14 }}>
          <Tile icon={Bell} size={44} />
          <View style={{ flex: 1, gap: 6 }}>
            <T size={15} w={700}>Your delivery address</T>
            <T color={c.slate[600]} selectable>{user?.email || '—'}</T>
            <Badge tone={user?.emailVerified ? 'green' : 'amber'} text={user?.emailVerified ? 'Verified' : 'Email verification required'} />
          </View>
        </View>
        <T color={c.slate[500]} style={{ marginVertical: 18 }}>You get an email about payments, deposits, withdrawals, transfers, security alerts and one-time codes.</T>
        <Button variant="secondary" title="Email settings" after={ArrowRight} onPress={() => go('/settings')} />
      </Panel>
    </Screen>
  );
}
