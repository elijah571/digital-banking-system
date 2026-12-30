import { ActivityIndicator, Linking, View } from 'react-native';
import { Stack } from 'expo-router';
import { ArrowRight, Landmark } from 'lucide-react-native';
import { WEBSITE_URL } from '../../config';
import { errorText, useCurrentUserQuery } from '../../store/api';
import { c } from '../../theme';
import { Button, LinkText, Notice, T, Tile } from '../../ui/kit';
import { useLastPayment } from '../../ui/pending';
import { DemoBanner, TopBar, useSignOut } from '../../ui/shell';

export const unstable_settings = { initialRouteName: 'index' };

const isStaff = (user) => Boolean(user.role !== 'USER' || user.roles?.length);

export default function BankLayout() {
  const { data: user, error, refetch } = useCurrentUserQuery();
  const leave = useSignOut();
  useLastPayment(user && !isStaff(user) ? user.id : undefined);
  if (user && !isStaff(user)) {
    return (
      <View style={{ flex: 1 }}>
        <DemoBanner />
        <TopBar />
        <Stack screenOptions={{ headerShown: false, contentStyle: { backgroundColor: c.canvas } }} />
      </View>
    );
  }
  return (
    <View style={{ flex: 1, backgroundColor: c.canvas }}>
      <DemoBanner />
      <View style={{ flex: 1, padding: 28, justifyContent: 'center', gap: 14 }}>
        {user ? (
          <>
            <Tile icon={Landmark} size={48} />
            <T accessibilityRole="header" size={24} w={700}>Staff tools are on the website</T>
            <T size={14} color={c.slate[600]}>This app is for customers. You are signed in as {user.fullName}. Open the website to review alerts, approvals and payouts.</T>
            <Button title="Open the website" after={ArrowRight} onPress={() => Linking.openURL(WEBSITE_URL)} />
          </>
        ) : error ? (
          <>
            <Notice>{errorText(error, 'Your page could not be loaded.')}</Notice>
            <Button title="Try again" onPress={refetch} />
          </>
        ) : <ActivityIndicator accessibilityLabel="Opening your page" color={c.gold[800]} />}
        {(user || error) && <LinkText title="Sign out" onPress={leave} style={{ alignSelf: 'center', marginTop: 8 }} />}
      </View>
    </View>
  );
}
