import { useState } from 'react';
import { useLocalSearchParams } from 'expo-router';
import { Pressable, View } from 'react-native';
import { ArrowRight, ChevronDown, CircleHelp, Plus, ShieldCheck } from 'lucide-react-native';
import { c } from '../../theme';
import { useTicketsQuery } from '../../store/api';
import { Badge, Button, ListTools, PageHeader, Pager, Panel, T, Tile } from '../../ui/kit';
import { go, Screen } from '../../ui/shell';
import { NewTicket, TicketTalk, ticketState } from '../../ui/tickets';
import { localTime } from '../../utils/time';
import { newest, oldest, useList } from '../../utils/useList';

const SORTS = [newest('updatedAt'), oldest('updatedAt')];

const SHORTCUTS = [
  [CircleHelp, 'Transfer status', 'See your transaction history and share a receipt.', 'Open transactions', '/transactions'],
  [ShieldCheck, 'Account security', 'Change your password or your 4-digit transaction PIN.', 'Open security settings', '/security'],
];
const QUESTIONS = [
  ['How long do transfers take?', 'Transfers between Eli‑Pay accounts are instant. A transfer to another bank usually takes a few minutes.'],
  ['How do I change my transaction PIN?', 'Open Settings, then Security & PIN. Press “Email me a code”, and enter the 6-digit code with your password and your new PIN.'],
  ['Where can I get my account statement?', 'Open Transactions and press “Statement”. Choose PDF or CSV. You can save the file or send it to someone.'],
  ['How do I get a higher limit?', 'Open Upgrade account. You need your 11-digit BVN, a proof of address and a short face video.'],
];

export default function Support() {
  const [open, setOpen] = useState(null);
  const { ticket: wanted } = useLocalSearchParams();   // from a notification
  const [ticket, setTicket] = useState(Number(wanted) || null);
  const { data: tickets = [], isLoading, isError } = useTicketsQuery(undefined, { pollingInterval: 10000, skipPollingIfUnfocused: true });
  const { rows, total, tools, pager } = useList(tickets, { textOf: (item) => `${item.subject} ${item.id} ${ticketState(item.status)[0]}`, sorts: SORTS });
  if (ticket === 'new') return <NewTicket onBack={() => setTicket(null)} onOpened={setTicket} />;
  if (ticket) return <TicketTalk number={ticket} onBack={() => setTicket(null)} />;
  return (
    <Screen>
      <PageHeader title="Help centre" description="Write to our support team, report a problem, or find a quick answer." />
      <Button icon={Plus} title="New ticket" onPress={() => setTicket('new')} style={{ marginBottom: 14 }} />
      <Panel style={{ paddingHorizontal: 18, paddingVertical: 6, marginBottom: 14 }}>
        <T size={15} w={700} style={{ paddingVertical: 10 }}>Your tickets</T>
        {!tickets.length && (
          <T color={c.slate[500]} style={{ paddingBottom: 12 }}>{isLoading ? 'Loading…' : isError ? 'Your tickets could not be loaded.' : 'You have no tickets yet.'}</T>
        )}
        {tickets.length > 0 && <ListTools {...tools} placeholder="Subject or number" />}
        {tickets.length > 0 && !total && <T color={c.slate[500]} style={{ paddingBottom: 12 }}>No ticket matches.</T>}
        {rows.map((item) => (
          <Pressable key={item.id} accessibilityRole="button" onPress={() => setTicket(item.id)}
            style={({ pressed }) => ({ flexDirection: 'row', alignItems: 'center', gap: 10, paddingVertical: 13, borderTopWidth: 1, borderColor: c.slate[100], opacity: pressed ? 0.6 : 1 })}>
            <View style={{ flex: 1 }}>
              <T size={14} w={item.unread ? 700 : 500}>{item.subject}</T>
              <T size={11} color={c.slate[500]}>Ticket {item.id}, {localTime(item.updatedAt)}</T>
            </View>
            {item.unread && <View accessible accessibilityLabel="New answer" style={{ width: 8, height: 8, borderRadius: 4, backgroundColor: c.rose[600] }} />}
            <Badge text={ticketState(item.status)[0]} tone={ticketState(item.status)[1]} />
          </Pressable>
        ))}
        <Pager {...pager} />
      </Panel>
      {SHORTCUTS.map(([icon, title, text, action, path]) => (
        <Panel key={path} style={{ padding: 18, marginBottom: 14 }}>
          <Tile icon={icon} />
          <T size={15} w={700} style={{ marginTop: 12 }}>{title}</T>
          <T color={c.slate[500]} style={{ marginTop: 3, marginBottom: 14 }}>{text}</T>
          <Button variant="secondary" title={action} after={ArrowRight} onPress={() => go(path)} />
        </Panel>
      ))}
      <Panel style={{ padding: 18 }}>
        <T size={15} w={700} style={{ marginBottom: 6 }}>Frequently asked questions</T>
        {QUESTIONS.map(([question, answer], index) => (
          <Pressable key={question} accessibilityRole="button" accessibilityState={{ expanded: open === index }} onPress={() => setOpen(open === index ? null : index)}
            style={{ paddingVertical: 14, borderTopWidth: index ? 1 : 0, borderColor: c.slate[100] }}>
            <View style={{ flexDirection: 'row', alignItems: 'center', gap: 10 }}>
              <T w={600} style={{ flex: 1 }}>{question}</T>
              <ChevronDown size={16} color={c.slate[400]} style={{ transform: [{ rotate: open === index ? '180deg' : '0deg' }] }} />
            </View>
            {open === index && <T color={c.slate[500]} style={{ marginTop: 7 }}>{answer}</T>}
          </Pressable>
        ))}
      </Panel>
    </Screen>
  );
}
