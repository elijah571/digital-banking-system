import { useState } from 'react';
import { ActivityIndicator, FlatList, Image, KeyboardAvoidingView, Modal as RNModal, Pressable, StyleSheet, Text, TextInput, View } from 'react-native';
import { Check, ChevronDown, ChevronLeft, ChevronRight, Eye, EyeOff, Search, X } from 'lucide-react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { c } from '../theme';

const FONTS = { 400: 'Inter_400Regular', 500: 'Inter_500Medium', 600: 'Inter_600SemiBold', 700: 'Inter_700Bold' };

/** Text in the bank's font. `w` is the weight. */
export function T({ size = 13, w = 400, color = c.ink, style, children, ...props }) {
  return (
    <Text maxFontSizeMultiplier={1.4} {...props} style={[{ fontFamily: FONTS[w], fontSize: size, lineHeight: Math.round(size * 1.45), color }, style]}>
      {children}
    </Text>
  );
}

export function Panel({ children, style, dark }) {
  return <View style={[s.panel, dark && { backgroundColor: c.ink, borderColor: c.ink }, style]}>{children}</View>;
}

const BUTTONS = {
  primary: [c.brand, c.ink, c.brand],
  secondary: [c.white, c.ink, c.slate[200]],
  dark: [c.ink, c.white, c.ink],
  glass: ['rgba(255,255,255,0.1)', c.white, 'rgba(255,255,255,0.15)'],
  danger: [c.rose[600], c.white, c.rose[600]],
};

export function Button({ title, icon: Icon, after: After, onPress, variant = 'primary', loading = false, loadingText, disabled, style }) {
  const [background, color, border] = BUTTONS[variant];
  const off = disabled || loading;
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityState={{ disabled: Boolean(off), busy: loading }}
      disabled={off}
      onPress={onPress}
      style={({ pressed }) => [s.button, { backgroundColor: background, borderColor: border, opacity: off ? 0.5 : pressed ? 0.8 : 1 }, style]}
    >
      {loading ? <ActivityIndicator size="small" color={color} /> : Icon && <Icon size={16} color={color} />}
      <T size={14} w={600} color={color} numberOfLines={1}>{loading && loadingText ? loadingText : title}</T>
      {!loading && After && <After size={16} color={color} />}
    </Pressable>
  );
}

export function LinkText({ title, onPress, style, disabled, color = c.gold[800], size = 13 }) {
  return (
    <Pressable accessibilityRole="button" onPress={onPress} disabled={disabled} hitSlop={10} style={({ pressed }) => [{ opacity: disabled || pressed ? 0.5 : 1 }, style]}>
      <T size={size} w={600} color={color}>{title}</T>
    </Pressable>
  );
}

function Label({ label, required }) {
  return label ? (
    <T size={13} w={600} color={c.slate[700]} style={{ marginBottom: 7 }}>
      {label}{required && <T size={13} w={600} color={c.rose[600]}> *</T>}
    </T>
  ) : null;
}

export function Field({ label, required, hint, error, secureTextEntry, readOnly, style, inputStyle, ...input }) {
  const [focused, setFocused] = useState(false);
  const [shown, setShown] = useState(false);
  const Icon = shown ? EyeOff : Eye;
  return (
    <View style={style}>
      <Label label={label} required={required} />
      <View style={[s.control, focused && s.focused, error && { borderColor: c.rose[400] }, readOnly && { backgroundColor: c.slate[50] }]}>
        <TextInput
          accessibilityLabel={label}
          placeholderTextColor={c.slate[400]}
          maxFontSizeMultiplier={1.4}
          {...input}
          editable={!readOnly && input.editable !== false}
          secureTextEntry={secureTextEntry && !shown}
          onFocus={() => setFocused(true)}
          onBlur={() => setFocused(false)}
          style={[s.input, inputStyle]}
        />
        {secureTextEntry && (
          <Pressable accessibilityRole="button" accessibilityLabel={shown ? 'Hide password' : 'Show password'} onPress={() => setShown(!shown)} hitSlop={8} style={{ paddingHorizontal: 13 }}>
            <Icon size={18} color={c.slate[400]} />
          </Pressable>
        )}
      </View>
      {(error || hint) && <T size={12} w={error ? 500 : 400} color={error ? c.rose[600] : c.slate[500]} style={{ marginTop: 6 }}>{error || hint}</T>}
    </View>
  );
}

export function SearchField({ label = 'Search', style, ...input }) {
  return (
    <View style={style}>
      <Field accessibilityLabel={label} autoCorrect={false} autoCapitalize="none" returnKeyType="search" {...input} inputStyle={{ paddingLeft: 40 }} />
      <Search size={16} color={c.slate[400]} style={{ position: 'absolute', left: 14, top: 16, pointerEvents: 'none' }} />
    </View>
  );
}

/** A choice from a list. The list opens from the bottom of the phone. A long list, such as the banks, is `searchable`. */
export function Select({ label, hideLabel, required, value, options, placeholder = 'Choose', searchable, onChange, style }) {
  const [open, setOpen] = useState(false);
  const [text, setText] = useState('');
  const words = text.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const found = options.filter((option) => words.every((word) => option.label.toLowerCase().includes(word)));
  const close = () => {
    setOpen(false);
    setText('');
  };
  const insets = useSafeAreaInsets();
  const chosen = options.find((option) => option.value === value);
  return (
    <View style={style}>
      {!hideLabel && <Label label={label} required={required} />}
      <Pressable accessibilityRole="button" accessibilityLabel={`${label}: ${chosen?.label || placeholder}`} onPress={() => setOpen(true)} style={[s.control, { paddingHorizontal: 14 }]}>
        <T size={14} color={chosen ? c.ink : c.slate[400]} numberOfLines={1} style={{ flex: 1 }}>{chosen?.label || placeholder}</T>
        <ChevronDown size={16} color={c.slate[500]} />
      </Pressable>
      <RNModal visible={open} transparent animationType="slide" onRequestClose={close} statusBarTranslucent navigationBarTranslucent>
        <Pressable accessibilityLabel="Close the list" style={s.backdrop} onPress={close} />
        <KeyboardAvoidingView behavior="padding" pointerEvents="box-none" style={{ flex: 1 }}>
        <View style={[s.sheet, { paddingBottom: insets.bottom + 12 }, searchable && { height: '75%', maxHeight: '92%' }]}>
          <T size={16} w={700} style={{ padding: 18, paddingBottom: 10 }}>{label}</T>
          {searchable && <SearchField label="Search the list" placeholder="Type a part of the name" value={text} onChangeText={setText} style={{ marginHorizontal: 18, marginBottom: 10 }} />}
          <FlatList
            data={found}
            keyboardShouldPersistTaps="handled"
            keyExtractor={(option) => String(option.value)}
            ListEmptyComponent={<T color={c.slate[500]} style={{ padding: 18 }}>{text ? 'Nothing has this name.' : 'Nothing to choose yet.'}</T>}
            renderItem={({ item }) => (
              <Pressable accessibilityRole="button" onPress={() => { onChange(item.value); close(); }} style={({ pressed }) => [s.option, pressed && { backgroundColor: c.slate[50] }]}>
                <T size={14} w={item.value === value ? 600 : 400} style={{ flex: 1 }}>{item.label}</T>
                {item.value === value && <Check size={17} color={c.gold[800]} />}
              </Pressable>
            )}
          />
        </View>
        </KeyboardAvoidingView>
      </RNModal>
    </View>
  );
}

/** The search box, the ways to sort, and buttons that filter. Spread `tools` of useList into it. */
export function ListTools({ text, onText, sorts, sort, onSort, placeholder, options, value, onChange, style }) {
  return (
    <View style={[{ gap: 10, marginBottom: 12 }, style]}>
      <SearchField placeholder={placeholder} value={text} onChangeText={onText} />
      <Select label="Sort by" hideLabel value={sort} options={sorts.map(([key, label]) => ({ value: key, label }))} onChange={onSort} />
      {options && (
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
          {options.map(([key, label]) => (
            <Pressable key={key} accessibilityRole="button" accessibilityState={{ selected: value === key }} onPress={() => onChange(key)}
              style={{ minHeight: 40, borderRadius: 12, paddingHorizontal: 14, justifyContent: 'center', borderWidth: 1, borderColor: value === key ? c.ink : c.slate[200], backgroundColor: value === key ? c.ink : c.white }}>
              <T size={12.5} w={600} color={value === key ? c.white : c.slate[600]}>{label}</T>
            </Pressable>
          ))}
        </View>
      )}
    </View>
  );
}

/** The page buttons under a list. Without a second page it only says how many rows there are. */
export function Pager({ page, size, total, onPage, style }) {
  if (!total) return null;
  const pages = Math.ceil(total / size);
  const button = (label, Icon, to, off) => (
    <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{ disabled: off }} disabled={off} onPress={() => onPage(to)}
      style={({ pressed }) => ({ width: 44, height: 44, borderRadius: 12, borderWidth: 1, borderColor: c.slate[200], backgroundColor: c.white, alignItems: 'center', justifyContent: 'center', opacity: off ? 0.4 : pressed ? 0.6 : 1 })}>
      <Icon size={18} color={c.ink} />
    </Pressable>
  );
  return (
    <View style={[s.between, { gap: 10, paddingVertical: 12 }, style]}>
      <T size={12} color={c.slate[500]} accessibilityLiveRegion="polite" style={{ flex: 1 }}>{page * size + 1} to {Math.min(total, (page + 1) * size)} of {total}</T>
      {pages > 1 && button('Previous page', ChevronLeft, page - 1, page === 0)}
      {pages > 1 && <T size={12} w={600}>{page + 1} of {pages}</T>}
      {pages > 1 && button('Next page', ChevronRight, page + 1, page >= pages - 1)}
    </View>
  );
}

const GREEN = ['Success', 'Approved', 'Active', 'ACTIVE', 'COMPLETED', 'SUCCESSFUL', 'VERIFIED'];
const RED = ['BLOCKED', 'FAILED', 'REJECTED', 'CANCELLED', 'REVERSED'];
const AMBER = ['FLAGGED', 'EXPIRED', 'PENDING', 'PENDING_APPROVAL', 'PENDING_VERIFICATION', 'PENDING_REVIEW'];
const TONES = {
  green: [c.green[50], c.green[600], c.green[200]],
  amber: [c.amber[50], c.amber[700], c.amber[200]],
  red: [c.rose[50], c.rose[700], c.rose[200]],
  gold: [c.gold[50], c.gold[800], c.gold[200]],
  slate: [c.slate[100], c.slate[600], c.slate[200]],
};

export function Badge({ text, tone }) {
  const kind = tone || (GREEN.includes(text) ? 'green' : RED.includes(text) ? 'red' : AMBER.includes(text) ? 'amber' : 'slate');
  const [background, color, border] = TONES[kind];
  return (
    <View style={[s.badge, { backgroundColor: background, borderColor: border }]}>
      <T size={11} w={600} color={color}>{String(text || '').replaceAll('_', ' ')}</T>
    </View>
  );
}

export function Tile({ icon: Icon, bg = c.gold[50], color = c.gold[800], size = 40 }) {
  return (
    <View style={{ width: size, height: size, borderRadius: 12, backgroundColor: bg, alignItems: 'center', justifyContent: 'center' }}>
      <Icon size={size * 0.45} color={color} />
    </View>
  );
}

const BOXES = {
  error: [c.rose[50], c.rose[100], c.rose[700]],
  success: [c.green[50], c.green[100], c.green[800]],
  amber: [c.amber[50], c.amber[200], c.amber[800]],
  gold: [c.gold[50], c.gold[200], c.slate[700]],
};

export function Notice({ kind = 'error', icon: Icon, children, style }) {
  if (!children) return null;
  const [background, border, color] = BOXES[kind];
  return (
    <View accessibilityRole={kind === 'error' ? 'alert' : undefined} style={[s.notice, { backgroundColor: background, borderColor: border }, style]}>
      {Icon && <Icon size={16} color={color} style={{ marginTop: 1 }} />}
      <View style={{ flex: 1 }}>{typeof children === 'string' ? <T size={13} w={kind === 'success' ? 600 : 400} color={color}>{children}</T> : children}</View>
    </View>
  );
}

export function PageHeader({ title, description, children }) {
  return (
    <View style={{ marginBottom: 20 }}>
      <T accessibilityRole="header" size={26} w={700} style={{ letterSpacing: -0.7, lineHeight: 32 }}>{title}</T>
      {description && <T size={14} color={c.slate[500]} style={{ marginTop: 6 }}>{description}</T>}
      {children && <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8, marginTop: 14 }}>{children}</View>}
    </View>
  );
}

export function Heading({ title, action, onAction }) {
  return (
    <View style={[s.between, { marginBottom: 14 }]}>
      <T accessibilityRole="header" size={15} w={700}>{title}</T>
      {action && (onAction ? <LinkText size={12} title={action} onPress={onAction} /> : <T size={11} color={c.slate[500]}>{action}</T>)}
    </View>
  );
}

/** Rows with a name on the left and a value on the right. */
export function Facts({ rows }) {
  return rows.map(([label, value], index) => (
    <View key={label} style={[s.between, { paddingVertical: 12, gap: 14, borderTopWidth: index ? 1 : 0, borderColor: c.slate[100] }]}>
      <T color={c.slate[500]}>{label}</T>
      <T w={600} selectable style={{ flexShrink: 1, textAlign: 'right' }}>{value}</T>
    </View>
  ));
}

export function Checks({ items }) {
  return items.map((item) => (
    <View key={item} style={{ flexDirection: 'row', gap: 9, marginTop: 11 }}>
      <Check size={15} color={c.green[600]} style={{ marginTop: 2 }} />
      <T color={c.slate[600]} style={{ flex: 1 }}>{item}</T>
    </View>
  ));
}

export function Brand({ compact }) {
  return (
    <View style={{ flexDirection: 'row', alignItems: 'center', gap: 11 }}>
      <Image source={require('../../assets/logo.png')} accessibilityLabel="Eli-Pay logo" style={{ width: 36, height: 36 }} />
      {!compact && (
        <View>
          <T size={13} w={700} color={c.white} style={{ letterSpacing: 1.4 }}>ELI‑PAY</T>
          <T size={9.5} w={500} color="#A7A49B" style={{ letterSpacing: 1.6 }}>DIGITAL BANK</T>
        </View>
      )}
    </View>
  );
}

/** A box in the middle of the screen. */
export function Dialog({ onClose, locked, children }) {
  return (
    <RNModal visible transparent animationType="fade" onRequestClose={locked ? undefined : onClose} statusBarTranslucent navigationBarTranslucent>
      <View style={s.center}>
        <Pressable accessibilityLabel="Close" style={s.backdrop} onPress={locked ? undefined : onClose} />
        <Panel style={{ width: '100%', maxWidth: 400, padding: 22 }}>
          {!locked && (
            <Pressable accessibilityRole="button" accessibilityLabel="Close" onPress={onClose} hitSlop={10} style={{ position: 'absolute', right: 16, top: 16, zIndex: 2 }}>
              <X size={19} color={c.slate[400]} />
            </Pressable>
          )}
          {children}
        </Panel>
      </View>
    </RNModal>
  );
}

const s = StyleSheet.create({
  panel: {
    backgroundColor: c.white, borderRadius: 16, borderWidth: 1, borderColor: c.slate[200], overflow: 'hidden',
    boxShadow: '0 2px 6px rgba(23, 23, 23, 0.045)',
  },
  button: { minHeight: 46, borderRadius: 12, borderWidth: 1, paddingHorizontal: 16, flexDirection: 'row', alignItems: 'center', justifyContent: 'center', gap: 8 },
  control: { minHeight: 48, borderRadius: 12, borderWidth: 1, borderColor: c.slate[200], backgroundColor: c.white, flexDirection: 'row', alignItems: 'center' },
  focused: { borderColor: c.brand, boxShadow: '0 0 0 3px rgba(214, 169, 40, 0.25)' },
  input: { flex: 1, minWidth: 0, minHeight: 46, paddingHorizontal: 14, fontFamily: FONTS[400], fontSize: 15, color: c.ink },
  badge: { borderRadius: 99, borderWidth: 1, paddingHorizontal: 10, paddingVertical: 3, alignSelf: 'flex-start' },
  notice: { borderRadius: 12, borderWidth: 1, padding: 13, flexDirection: 'row', gap: 9 },
  between: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  backdrop: { ...StyleSheet.absoluteFillObject, backgroundColor: 'rgba(17,17,15,0.45)' },
  sheet: { marginTop: 'auto', maxHeight: '70%', backgroundColor: c.white, borderTopLeftRadius: 20, borderTopRightRadius: 20 },
  option: { flexDirection: 'row', alignItems: 'center', gap: 10, paddingHorizontal: 18, minHeight: 50, borderTopWidth: 1, borderColor: c.slate[100] },
  center: { flex: 1, justifyContent: 'center', alignItems: 'center', padding: 20, paddingBottom: '35%' },
});
