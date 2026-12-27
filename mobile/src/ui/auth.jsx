import { KeyboardAvoidingView, ScrollView, View } from 'react-native';
import { Check } from 'lucide-react-native';
import { c } from '../theme';
import { Brand, Button, T, Tile } from './kit';

export function AuthPage({ eyebrow, title, description, children }) {
  return (
    <KeyboardAvoidingView behavior="padding" style={{ flex: 1, backgroundColor: c.white }}>
      <ScrollView contentContainerStyle={{ flexGrow: 1, justifyContent: 'center', padding: 24 }} keyboardShouldPersistTaps="handled">
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: 11, marginBottom: 34 }}><Brand compact /><T size={15} w={700}>ELI‑PAY</T></View>
        <T size={11} w={700} color={c.gold[800]} style={{ letterSpacing: 1.6 }}>{eyebrow}</T>
        <T accessibilityRole="header" size={29} w={700} style={{ marginTop: 6, letterSpacing: -0.7, lineHeight: 36 }}>{title}</T>
        <T size={14} color={c.slate[500]} style={{ marginTop: 6, marginBottom: 26 }}>{description}</T>
        <View style={{ gap: 16 }}>{children}</View>
      </ScrollView>
    </KeyboardAvoidingView>
  );
}

export function Done({ title, children, onBack, extra }) {
  return (
    <View style={{ flex: 1, backgroundColor: c.white, padding: 28, alignItems: 'center', justifyContent: 'center' }}>
      <Tile icon={Check} size={56} bg={c.green[50]} color={c.green[600]} />
      <T size={23} w={700} style={{ marginTop: 18 }}>{title}</T>
      <T size={14} color={c.slate[500]} style={{ marginTop: 8, textAlign: 'center' }}>{children}</T>
      <Button title="Back to sign in" onPress={onBack} style={{ marginTop: 24, alignSelf: 'stretch' }} />
      {extra}
    </View>
  );
}
