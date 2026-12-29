import { useState } from 'react';
import { View } from 'react-native';
import { ArrowLeft, Send } from 'lucide-react-native';
import { errorText, useCloseTicketMutation, useOpenTicketMutation, useTicketQuery, useWriteTicketMutation } from '../store/api';
import { c } from '../theme';
import { localTime } from '../utils/time';
import { Badge, Button, Field, Notice, PageHeader, Panel, Select, T } from './kit';
import { Screen, useShell } from './shell';

const CATEGORIES = [
  ['TRANSFER', 'A transfer'],
  ['CARD_DEPOSIT', 'Adding money by card'],
  ['WITHDRAWAL', 'A withdrawal'],
  ['ACCOUNT', 'My account is blocked or wrong'],
  ['IDENTITY', 'Identity check or upgrade'],
  ['FRAUD', 'Report fraud'],
  ['COMPLAINT', 'Make a complaint'],
  ['APP_PROBLEM', 'The app or website has a problem'],
  ['OTHER', 'Something else'],
].map(([value, label]) => ({ value, label }));

export const ticketState = (status) =>
  ({ WAITING: ['We are working on it', 'amber'], ANSWERED: ['We answered', 'green'], CLOSED: ['Closed', 'slate'] })[status] || [status, 'slate'];

const BIG = { multiline: true, maxLength: 4000, inputStyle: { minHeight: 110, paddingTop: 12, textAlignVertical: 'top' } };

export function NewTicket({ onBack, onOpened }) {
  const { notify } = useShell();
  const [form, setForm] = useState({ category: 'TRANSFER', subject: '', message: '' });
  const [openTicket, { isLoading }] = useOpenTicketMutation();
  const change = (name) => (value) => setForm((old) => ({ ...old, [name]: value }));
  const send = async () => {
    try {
      const talk = await openTicket({ ...form, subject: form.subject.trim(), message: form.message.trim() }).unwrap();
      onOpened(talk.ticket.id);
    } catch (failure) {
      notify(errorText(failure, 'Your message was not sent. Please try again.'), 'error');
    }
  };
  return (
    <Screen>
      <PageHeader title="New ticket" description="Tell us what happened. We answer you here and by email." />
      <Panel style={{ padding: 18, gap: 16 }}>
        <Select label="About" value={form.category} options={CATEGORIES} onChange={change('category')} />
        <Field label="Subject" required maxLength={120} placeholder="My transfer did not arrive" value={form.subject} onChangeText={change('subject')} />
        <Field label="Message" required placeholder="What happened, when, and the amount" value={form.message} onChangeText={change('message')}
          hint="Never write your PIN, password or a code here. Our staff never ask for them." {...BIG} />
        <Button title="Send ticket" loading={isLoading} loadingText="Sending…" disabled={!form.subject.trim() || !form.message.trim()} onPress={send} />
        <Button variant="secondary" title="Cancel" disabled={isLoading} onPress={onBack} />
      </Panel>
    </Screen>
  );
}

export function TicketTalk({ number, onBack }) {
  const { notify } = useShell();
  const { data, error } = useTicketQuery(number, { pollingInterval: 10000, skipPollingIfUnfocused: true, refetchOnMountOrArgChange: true });
  const [write, writing] = useWriteTicketMutation();
  const [close, closing] = useCloseTicketMutation();
  const [text, setText] = useState('');
  const run = (action, done) => action.unwrap().then(done).catch((failure) => notify(errorText(failure, 'This did not work. Please try again.'), 'error'));
  const ticket = data?.ticket;
  return (
    <Screen>
      <Button variant="secondary" icon={ArrowLeft} title="All tickets" onPress={onBack} style={{ alignSelf: 'flex-start', marginBottom: 14 }} />
      {!ticket && (error ? <Notice>{errorText(error, 'This ticket could not be loaded.')}</Notice> : <T color={c.slate[500]}>Loading…</T>)}
      {ticket && (
        <>
          <Panel style={{ padding: 18, gap: 8, marginBottom: 14 }}>
            <T accessibilityRole="header" size={17} w={700}>{ticket.subject}</T>
            <T size={12} color={c.slate[500]}>Ticket {ticket.id}, {localTime(ticket.createdAt)}</T>
            <Badge text={ticketState(ticket.status)[0]} tone={ticketState(ticket.status)[1]} />
            {ticket.status !== 'CLOSED' && (
              <Button variant="secondary" title="My problem is solved" loading={closing.isLoading} onPress={() => run(close(number), () => {})} style={{ marginTop: 6 }} />
            )}
          </Panel>
          {data.messages.map((message) => {
            if (message.author === 'SYSTEM') {
              return <T key={message.id} size={11} color={c.slate[500]} style={{ textAlign: 'center', marginBottom: 12 }}>{message.body}, {localTime(message.createdAt)}</T>;
            }
            const mine = message.author === 'CUSTOMER';
            return (
              <View key={message.id} style={{
                alignSelf: mine ? 'flex-end' : 'flex-start', maxWidth: '86%', marginBottom: 12, borderRadius: 16, paddingHorizontal: 14, paddingVertical: 11,
                backgroundColor: mine ? c.ink : c.white, borderWidth: 1, borderColor: mine ? c.ink : c.slate[200],
              }}>
                <T size={11} w={600} color={mine ? c.slate[300] : c.slate[500]}>{mine ? 'You' : 'Eli‑Pay support'}</T>
                <T size={14} color={mine ? c.white : c.ink} style={{ marginVertical: 3 }}>{message.body}</T>
                <T size={10} color={mine ? c.slate[300] : c.slate[500]}>{localTime(message.createdAt)}</T>
              </View>
            );
          })}
          <Panel style={{ padding: 18, gap: 14 }}>
            <Field label={ticket.status === 'CLOSED' ? 'Write again to open this ticket' : 'Your message'} value={text} onChangeText={setText}
              placeholder="Never write your PIN or a code here" {...BIG} />
            <Button icon={Send} title="Send message" loading={writing.isLoading} loadingText="Sending…" disabled={!text.trim()}
              onPress={() => run(write({ number, message: text.trim() }), () => setText(''))} />
          </Panel>
        </>
      )}
    </Screen>
  );
}
