import { useState } from 'react';
import { Pressable, View } from 'react-native';
import { ArrowRight, ChevronDown, CircleHelp, ShieldCheck } from 'lucide-react-native';
import { c } from '../../theme';
import { Button, PageHeader, Panel, T, Tile } from '../../ui/kit';
import { go, Screen } from '../../ui/shell';

const SHORTCUTS = [
  [CircleHelp, 'Transfer status', 'See your transaction history and share a receipt.', 'Open transactions', '/transactions'],
  [ShieldCheck, 'Account security', 'Change your password or your 4-digit transaction PIN.', 'Open security settings', '/security'],
];
const QUESTIONS = [
  ['How long do transfers take?', 'Transfers between Eli‑Pay accounts are instant. A transfer to another bank usually takes a few minutes.'],
  ['How do I change my transaction PIN?', 'Open Settings, then Security & PIN. Press “Email me a code”, and enter the 6-digit code with your password and your new PIN.'],
  ['Where can I get my account statement?', 'Open Transactions and press “Share statement”. You can save the file or send it to someone.'],
  ['How do I get a higher limit?', 'Open Upgrade account. You need your 11-digit BVN, a proof of address and a short face video.'],
];

export default function Support() {
  const [open, setOpen] = useState(null);
  return (
    <Screen>
      <PageHeader title="Help centre" description="Quick answers and shortcuts for common questions." />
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
