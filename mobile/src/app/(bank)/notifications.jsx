import { useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { ArrowDownLeft, ArrowUpRight, Bell, MessageSquare, ShieldAlert, Trash2 } from 'lucide-react-native';
import {
  errorText, useCurrentUserQuery, useDeleteNotificationMutation, useDeleteNotificationsMutation, useNotificationsQuery,
  useReadNotificationMutation, useReadNotificationsMutation,
} from '../../store/api';
import { c } from '../../theme';
import { Button, Dialog, LinkText, ListTools, Notice, PageHeader, Pager, Panel, T, Tile } from '../../ui/kit';
import { go, Screen, useShell } from '../../ui/shell';
import { localTime } from '../../utils/time';
import { newest, oldest, useList } from '../../utils/useList';

const KINDS = [['', 'All'], ['NEW', 'Not read'], ['MONEY', 'Money'], ['SECURITY', 'Security']];
const SORTS = [newest('createdAt'), oldest('createdAt')];

const LOOKS = {
  MONEY_IN: [ArrowDownLeft, c.green[50], c.green[600]],
  MONEY_OUT: [ArrowUpRight, c.slate[100], c.slate[600]],
  SECURITY: [ShieldAlert, c.rose[50], c.rose[700]],
  ACCOUNT: [Bell, c.gold[50], c.gold[800]],
  SUPPORT: [MessageSquare, c.gold[50], c.gold[800]],
};

export default function Notifications() {
  const { notify } = useShell();
  const { data: user } = useCurrentUserQuery();
  const { data: notices, error } = useNotificationsQuery();
  const [markAllRead] = useReadNotificationsMutation();
  const [markRead] = useReadNotificationMutation();
  const [deleteOne] = useDeleteNotificationMutation();
  const [deleteAll] = useDeleteNotificationsMutation();
  const [shown, setShown] = useState(null);
  const [asking, setAsking] = useState(false);
  const items = notices?.items || [];
  const [kind, setKind] = useState('');
  const { rows, total, tools, pager } = useList(items.filter((item) => !kind || (kind === 'NEW' ? !item.read : item.kind.startsWith(kind))), {
    textOf: (item) => `${item.title} ${item.message}`, sorts: SORTS, about: kind,
  });

  const failed = (failure) => notify(errorText(failure, 'This did not work. Please try again.'), 'error');
  const open = (item) => {
    setShown(item);
    if (!item.read) markRead(item.id);
  };
  const remove = (item) => {
    setShown(null);
    deleteOne(item.id).unwrap().catch(failed);
  };
  const follow = ({ link }) => {
    setShown(null);
    go(`/support?ticket=${link.split('/')[1]}`);
  };

  return (
    <Screen>
      <PageHeader title="Notifications" description="Everything that happens on your account." />
      {!notices && error && <Notice>{errorText(error, 'Your notifications could not be loaded.')}</Notice>}
      {items.length > 0 && (
        <View style={{ flexDirection: 'row', justifyContent: 'space-between', marginBottom: 12 }}>
          <LinkText title="Mark all as read" disabled={!notices.unread} onPress={() => markAllRead(items[0].id)} />
          <LinkText title="Delete all" color={c.rose[700]} onPress={() => setAsking(true)} />
        </View>
      )}
      {items.length > 0 && <ListTools {...tools} placeholder="Search messages" options={KINDS} value={kind} onChange={setKind} />}
      {notices && (
        <Panel style={{ paddingLeft: 16, paddingRight: 6, paddingVertical: 4 }}>
          {!items.length && <T color={c.slate[500]} style={{ textAlign: 'center', paddingVertical: 28 }}>Nothing here yet. We tell you here when something happens on your account.</T>}
          {items.length > 0 && !total && <T color={c.slate[500]} style={{ textAlign: 'center', paddingVertical: 28 }}>No message matches.</T>}
          {rows.map((item, index) => {
            const [icon, background, color] = LOOKS[item.kind] || LOOKS.ACCOUNT;
            return (
              <View key={item.id} style={{ flexDirection: 'row', borderTopWidth: index ? 1 : 0, borderColor: c.slate[100] }}>
                <Pressable accessibilityRole="button" accessibilityLabel={`${item.title}. ${item.message}${item.read ? '' : ' New'}`} onPress={() => open(item)}
                  style={({ pressed }) => ({ flex: 1, flexDirection: 'row', gap: 12, paddingVertical: 14, opacity: pressed ? 0.6 : 1 })}>
                  <Tile icon={icon} size={38} bg={background} color={color} />
                  <View style={{ flex: 1, gap: 2 }}>
                    <T size={14} w={item.read ? 500 : 700}>{item.title}</T>
                    <T color={c.slate[600]} numberOfLines={2}>{item.message}</T>
                    <T size={11} color={c.slate[500]}>{localTime(item.createdAt)}</T>
                  </View>
                  {!item.read && <View style={{ width: 8, height: 8, borderRadius: 4, marginTop: 6, backgroundColor: c.rose[600] }} />}
                </Pressable>
                <Pressable accessibilityRole="button" accessibilityLabel={`Delete: ${item.title}`} onPress={() => remove(item)}
                  style={{ width: 44, alignItems: 'center', paddingTop: 22 }}>
                  <Trash2 size={17} color={c.slate[400]} />
                </Pressable>
              </View>
            );
          })}
        </Panel>
      )}
      <Pager {...pager} />
      <T size={12} color={c.slate[500]} style={{ marginTop: 14 }}>Money and security messages also go to {user?.email || 'your email'}.</T>

      {shown && (
        <Dialog onClose={() => setShown(null)}>
          <T accessibilityRole="header" size={17} w={700} style={{ paddingRight: 28 }}>{shown.title}</T>
          <T size={12} color={c.slate[500]} style={{ marginTop: 4 }}>{localTime(shown.createdAt)}</T>
          <ScrollView style={{ maxHeight: 260, marginVertical: 14 }}><T size={14} color={c.slate[700]}>{shown.message}</T></ScrollView>
          {shown.link && <Button title="Open the ticket" onPress={() => follow(shown)} style={{ marginBottom: 10 }} />}
          <Button variant="secondary" icon={Trash2} title="Delete" onPress={() => remove(shown)} />
        </Dialog>
      )}
      {asking && (
        <Dialog onClose={() => setAsking(false)}>
          <T accessibilityRole="header" size={17} w={700} style={{ paddingRight: 28 }}>Delete all notifications?</T>
          <T size={14} color={c.slate[600]} style={{ marginVertical: 14 }}>They cannot come back. Your transactions and statements stay.</T>
          <Button title="Yes, delete all" onPress={() => { setAsking(false); deleteAll(items[0].id).unwrap().catch(failed); }} style={{ marginBottom: 10 }} />
          <Button variant="secondary" title="Keep them" onPress={() => setAsking(false)} />
        </Dialog>
      )}
    </Screen>
  );
}
