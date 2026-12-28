import { useEffect } from 'react';
import { View } from 'react-native';
import { ArrowDownLeft, ArrowUpRight, Bell, ShieldAlert } from 'lucide-react-native';
import { errorText, useCurrentUserQuery, useNotificationsQuery, useReadNotificationsMutation } from '../../store/api';
import { c } from '../../theme';
import { Notice, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { Screen } from '../../ui/shell';
import { localTime } from '../../utils/time';

const LOOKS = {
  MONEY_IN: [ArrowDownLeft, c.green[50], c.green[600]],
  MONEY_OUT: [ArrowUpRight, c.slate[100], c.slate[600]],
  SECURITY: [ShieldAlert, c.rose[50], c.rose[700]],
  ACCOUNT: [Bell, c.gold[50], c.gold[800]],
};

export default function Notifications() {
  const { data: user } = useCurrentUserQuery();
  const { data: notices, error } = useNotificationsQuery();
  const [markRead] = useReadNotificationsMutation();
  const newest = notices?.items[0]?.id;
  const unread = notices?.unread;

  // The new ones keep their mark for a moment, so the person can see which are new.
  useEffect(() => {
    if (!unread || !newest) return undefined;
    const timer = setTimeout(() => markRead(newest), 2500);
    return () => clearTimeout(timer);
  }, [newest, unread, markRead]);

  return (
    <Screen>
      <PageHeader title="Notifications" description="Everything that happens on your account." />
      {!notices && error && <Notice>{errorText(error, 'Your notifications could not be loaded.')}</Notice>}
      {notices && (
        <Panel style={{ paddingHorizontal: 16, paddingVertical: 4 }}>
          {!notices.items.length && <T color={c.slate[500]} style={{ textAlign: 'center', paddingVertical: 28 }}>Nothing here yet. We tell you here when something happens on your account.</T>}
          {notices.items.map((item, index) => {
            const [icon, background, color] = LOOKS[item.kind] || LOOKS.ACCOUNT;
            return (
              <View key={item.id} style={{ flexDirection: 'row', gap: 12, paddingVertical: 14, borderTopWidth: index ? 1 : 0, borderColor: c.slate[100] }}>
                <Tile icon={icon} size={38} bg={background} color={color} />
                <View style={{ flex: 1, gap: 2 }}>
                  <T size={14} w={600}>{item.title}</T>
                  <T color={c.slate[600]}>{item.message}</T>
                  <T size={11} color={c.slate[500]}>{localTime(item.createdAt)}</T>
                </View>
                {!item.read && <View accessible accessibilityLabel="New" style={{ width: 8, height: 8, borderRadius: 4, marginTop: 6, backgroundColor: c.rose[600] }} />}
              </View>
            );
          })}
        </Panel>
      )}
      <T size={12} color={c.slate[500]} style={{ marginTop: 14 }}>Money and security messages also go to {user?.email || 'your email'}.</T>
    </Screen>
  );
}
