import { Pressable, View } from 'react-native';
import { router } from 'expo-router';
import { ChevronRight, LogOut, Shield } from 'lucide-react-native';
import { useCurrentUserQuery } from '../../store/api';
import { c } from '../../theme';
import { Badge, Button, Field, Heading, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { Screen, useSignOut } from '../../ui/shell';

export default function Settings() {
  const { data: user } = useCurrentUserQuery();
  const leave = useSignOut();
  return (
    <Screen>
      <PageHeader title="Settings" description="Review your profile and your security." />
      <Pressable accessibilityRole="button" onPress={() => router.push('/security')}>
        <Panel style={{ padding: 16, marginBottom: 14, flexDirection: 'row', alignItems: 'center', gap: 12 }}>
          <Tile icon={Shield} />
          <View style={{ flex: 1 }}><T size={14} w={700}>Security & PIN</T><T size={12} color={c.slate[500]}>Change your PIN or password, or freeze your account.</T></View>
          <ChevronRight size={18} color={c.slate[400]} />
        </Panel>
      </Pressable>
      <Panel style={{ padding: 18, gap: 14, marginBottom: 14 }}>
        <Heading title="Personal information" />
        <Field label="Full name" value={user?.fullName || ''} readOnly />
        <Field label="Email address" value={user?.email || ''} readOnly />
        <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}>
          <T size={12} color={c.slate[500]}>Email status:</T>
          <Badge tone={user?.emailVerified ? 'green' : 'amber'} text={user?.emailVerified ? 'Verified' : 'Unverified'} />
        </View>
        <T size={12} color={c.slate[500]}>To change your legal name or email address, please contact customer support.</T>
      </Panel>
      <Button variant="secondary" icon={LogOut} title="Sign out" onPress={leave} />
    </Screen>
  );
}
