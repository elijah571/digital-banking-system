import { createContext, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { KeyboardAvoidingView, Linking, Modal, Pressable, RefreshControl, ScrollView, StyleSheet, View } from 'react-native';
import { router, usePathname } from 'expo-router';
import { useDispatch } from 'react-redux';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import {
  AlertCircle, ArrowRight, ArrowUpRight, BadgeCheck, Bell, Check, CircleHelp, Fingerprint, Grid2X2, Info, LogOut, Menu, Plus,
  ReceiptText, Send, Settings, Users, Wallet, X,
} from 'lucide-react-native';
import { CODE_URL, DEMO } from '../config';
import { signOut } from '../session';
import { forgetFiles } from '../utils/statement';
import { signedOut } from '../store/auth';
import { api, useCurrentUserQuery, useNotificationsQuery } from '../store/api';
import { c } from '../theme';
import { greeting } from '../utils/time';
import { Brand, T } from './kit';

const Shell = createContext(null);
export const useShell = () => useContext(Shell);

/** Opens a page on top of the overview, so "back" always leads home. */
export function go(path) {
  if (router.canDismiss()) router.dismissAll();
  if (path !== '/') router.push(path);
}

export function ShellProvider({ children }) {
  const [toast, setToast] = useState(null);
  const [menu, setMenu] = useState(false);
  const value = useMemo(() => ({ notify: (message, type = 'info') => setToast({ message, type }), openMenu: () => setMenu(true) }), []);

  useEffect(() => {
    if (!toast) return undefined;
    const timer = setTimeout(() => setToast(null), 4000);
    return () => clearTimeout(timer);
  }, [toast]);

  return (
    <Shell.Provider value={value}>
      {children}
      {toast && <Toast toast={toast} onClose={() => setToast(null)} />}
      {menu && <Drawer onClose={() => setMenu(false)} />}
    </Shell.Provider>
  );
}

function Toast({ toast, onClose }) {
  const insets = useSafeAreaInsets();
  const Icon = toast.type === 'error' ? AlertCircle : toast.type === 'success' ? Check : Info;
  const color = toast.type === 'error' ? c.rose[400] : toast.type === 'success' ? c.green[300] : c.brand;
  return (
    <View accessibilityLiveRegion="polite" style={[s.toast, { bottom: insets.bottom + 18 }]}>
      <Icon size={17} color={color} />
      <T size={13} w={500} color={c.white} style={{ flex: 1 }}>{toast.message}</T>
      <Pressable accessibilityRole="button" accessibilityLabel="Close the message" onPress={onClose} hitSlop={12}><X size={16} color={c.slate[300]} /></Pressable>
    </View>
  );
}

export function DemoBanner() {
  const insets = useSafeAreaInsets();
  return (
    <View style={{ paddingTop: insets.top, backgroundColor: DEMO ? c.brand : c.white }}>
      {DEMO && (
        <T size={11} w={600} style={{ textAlign: 'center', paddingHorizontal: 14, paddingVertical: 6 }}>
          Demo project: not a real bank, and no real money.{' '}
          <T size={11} w={600} accessibilityRole="link" onPress={() => Linking.openURL(CODE_URL)} style={{ textDecorationLine: 'underline' }}>See the code</T>
        </T>
      )}
    </View>
  );
}

/** Asks for news while the app is open. A new message also shows for a moment, and then the balances load again. Returns how many are unread. */
function useNews() {
  const dispatch = useDispatch();
  const { notify } = useShell();
  const { data } = useNotificationsQuery(undefined, { pollingInterval: 10000, skipPollingIfUnfocused: true });
  const newest = useRef(null);
  useEffect(() => {
    if (!data) return;
    const top = data.items[0];
    if (newest.current !== null && top && top.id > newest.current) {
      const text = top.message.length > 120 ? `${top.message.slice(0, 120)}…` : top.message;
      notify(`${top.title}. ${text}`, top.kind === 'SECURITY' ? 'error' : 'success');
      dispatch(api.util.invalidateTags(['Account', 'Transaction', 'Payout', 'Deposit', 'Ticket']));
    }
    // Deleting the newest one must not make an older one look new.
    newest.current = Math.max(newest.current || 0, top?.id || 0);
  }, [data, dispatch, notify]);
  return data?.unread || 0;
}

const initials = (name) => (name || 'U').split(/\s+/).map((part) => part[0]).join('').slice(0, 2).toUpperCase();

export function TopBar() {
  const { openMenu } = useShell();
  const { data: user } = useCurrentUserQuery();
  const unread = useNews();
  return (
    <View style={s.topbar}>
      <Pressable accessibilityRole="button" accessibilityLabel="Open the menu" onPress={openMenu} style={s.square}><Menu size={19} color={c.ink} /></Pressable>
      <T size={15} w={700} style={{ marginLeft: 12, flex: 1 }}>Eli‑Pay</T>
      <View style={{ alignItems: 'flex-end', marginRight: 4 }}>
        <T size={11} color={c.slate[500]}>{greeting()},</T>
        <T size={13} w={600}>{user?.fullName?.split(' ')[0] || 'Customer'}</T>
      </View>
      <Pressable accessibilityRole="button" accessibilityLabel={unread ? `Notifications, ${unread} new` : 'Notifications'} onPress={() => go('/notifications')} style={s.square}>
        <Bell size={18} color={c.slate[500]} />
        {unread > 0 && <View style={s.count}><T size={10} w={700} color={c.white}>{unread > 99 ? '99+' : unread}</T></View>}
      </Pressable>
    </View>
  );
}

const LINKS = [
  ['Overview', '/', Grid2X2],
  ['My accounts', '/accounts', Wallet],
  ['Transfers', '/transfers', Send],
  ['Add money', '/add-money', Plus],
  ['Withdraw', '/withdraw', ArrowUpRight],
  ['Identity verification', '/kyc', Fingerprint],
  ['Upgrade account', '/account-upgrade', BadgeCheck],
  ['Transactions', '/transactions', ReceiptText],
  ['Beneficiaries', '/beneficiaries', Users],
  ['Notifications', '/notifications', Bell],
  ['Help and tickets', '/support', CircleHelp],
];
const TRANSFER_STEPS = ['/transfer-review', '/verify', '/transfer-status'];

function Drawer({ onClose }) {
  const path = usePathname();
  const insets = useSafeAreaInsets();
  const { data: user } = useCurrentUserQuery();
  const leave = useSignOut();
  const open = (target) => {
    onClose();
    if (target !== path) go(target);
  };
  const link = ([label, target, Icon]) => {
    const active = path === target || (target === '/transfers' && TRANSFER_STEPS.includes(path)) || (target === '/settings' && path === '/security');
    return (
      <Pressable key={target} accessibilityRole="button" accessibilityState={{ selected: active }} onPress={() => open(target)}
        style={({ pressed }) => [s.link, active && { borderColor: c.brand, backgroundColor: 'rgba(255,255,255,0.1)' }, pressed && { backgroundColor: 'rgba(255,255,255,0.06)' }]}>
        <Icon size={18} color={active ? c.brand : '#A7A49B'} strokeWidth={1.8} />
        <T size={14} w={500} color={active ? c.white : '#A7A49B'}>{label}</T>
      </Pressable>
    );
  };
  return (
    <Modal visible transparent animationType="fade" onRequestClose={onClose} statusBarTranslucent navigationBarTranslucent>
      <Pressable accessibilityLabel="Close the menu" style={[StyleSheet.absoluteFill, { backgroundColor: 'rgba(17,17,15,0.45)' }]} onPress={onClose} />
      <View style={[s.drawer, { paddingTop: insets.top + 18, paddingBottom: insets.bottom + 14 }]}>
        <View style={s.drawerHead}>
          <Brand />
          <Pressable accessibilityRole="button" accessibilityLabel="Close the menu" onPress={onClose} hitSlop={10}><X size={20} color="#A7A49B" /></Pressable>
        </View>
        <ScrollView contentContainerStyle={{ flexGrow: 1 }} showsVerticalScrollIndicator={false}>
          <T size={10.5} w={700} color="#8E8B82" style={s.group}>WORKSPACE</T>
          {LINKS.map(link)}
          <T size={10.5} w={700} color="#8E8B82" style={s.group}>PREFERENCES</T>
          {link(['Settings', '/settings', Settings])}
          <Pressable accessibilityRole="button" onPress={() => open('/support')} style={s.help}>
            <View style={{ flexDirection: 'row', gap: 8, alignItems: 'center' }}><CircleHelp size={16} color={c.green[300]} /><T size={13} w={600} color={c.white}>Need a hand?</T></View>
            <T size={12} color="#A7A49B" style={{ marginTop: 5 }}>Write to our support team.</T>
            <View style={{ flexDirection: 'row', gap: 5, alignItems: 'center', marginTop: 7 }}><T size={12} w={600} color={c.green[300]}>Visit help centre</T><ArrowRight size={13} color={c.green[300]} /></View>
          </Pressable>
        </ScrollView>
        <View style={s.person}>
          <View style={s.avatar}><T size={12} w={700} color={c.white}>{initials(user?.fullName)}</T></View>
          <View style={{ flex: 1 }}>
            <T size={13} w={600} color={c.white} numberOfLines={1}>{user?.fullName || 'Your account'}</T>
            <T size={11} color="#A7A49B" numberOfLines={1}>{user?.email}</T>
          </View>
          <Pressable accessibilityRole="button" accessibilityLabel="Sign out" onPress={() => { onClose(); leave(); }} hitSlop={10}><LogOut size={18} color="#A7A49B" /></Pressable>
        </View>
      </View>
    </Modal>
  );
}

export function useSignOut() {
  const dispatch = useDispatch();
  return () => {
    forgetFiles();
    signOut();
    dispatch(signedOut());
  };
}

/** One page: it scrolls, moves up for the keyboard, and loads again when it is pulled down. */
export function Screen({ children, scroll = true }) {
  const dispatch = useDispatch();
  const insets = useSafeAreaInsets();
  const [pulling, setPulling] = useState(false);
  const refresh = () => {
    setPulling(true);
    dispatch(api.util.invalidateTags(['User', 'Account', 'Transaction', 'Payout', 'Deposit', 'Notification', 'Ticket']));
    setTimeout(() => setPulling(false), 900);
  };
  const padding = { padding: 18, paddingBottom: insets.bottom + 32 };
  return (
    <KeyboardAvoidingView behavior="padding" style={{ flex: 1, backgroundColor: c.canvas }}>
      {scroll ? (
        <ScrollView contentContainerStyle={padding} keyboardShouldPersistTaps="handled"
          refreshControl={<RefreshControl refreshing={pulling} onRefresh={refresh} tintColor={c.gold[800]} colors={[c.gold[800]]} />}>
          {children}
        </ScrollView>
      ) : children(padding)}
    </KeyboardAvoidingView>
  );
}

const s = StyleSheet.create({
  toast: { position: 'absolute', left: 18, right: 18, flexDirection: 'row', alignItems: 'center', gap: 11, backgroundColor: c.ink, borderRadius: 16, paddingHorizontal: 16, paddingVertical: 13, boxShadow: '0 12px 28px rgba(23,23,23,0.3)' },
  topbar: { flexDirection: 'row', alignItems: 'center', gap: 8, paddingHorizontal: 18, paddingVertical: 10, backgroundColor: c.canvas, borderBottomWidth: 1, borderColor: c.slate[200] },
  count: { position: 'absolute', top: -6, right: -6, minWidth: 18, height: 18, borderRadius: 9, paddingHorizontal: 4, backgroundColor: c.rose[600], alignItems: 'center', justifyContent: 'center' },
  square: { width: 42, height: 42, borderRadius: 12, borderWidth: 1, borderColor: c.slate[200], backgroundColor: c.white, alignItems: 'center', justifyContent: 'center' },
  drawer: { width: '82%', maxWidth: 320, flex: 1, backgroundColor: c.ink, paddingHorizontal: 16 },
  drawerHead: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingHorizontal: 8, marginBottom: 6 },
  group: { letterSpacing: 1.7, paddingHorizontal: 12, marginTop: 20, marginBottom: 7 },
  link: { flexDirection: 'row', alignItems: 'center', gap: 12, paddingHorizontal: 12, minHeight: 44, borderRadius: 12, borderLeftWidth: 2, borderColor: 'transparent', marginBottom: 2 },
  help: { marginTop: 22, marginBottom: 14, borderRadius: 16, borderWidth: 1, borderColor: 'rgba(255,255,255,0.1)', backgroundColor: 'rgba(255,255,255,0.06)', padding: 14 },
  person: { flexDirection: 'row', alignItems: 'center', gap: 11, borderTopWidth: 1, borderColor: 'rgba(255,255,255,0.1)', paddingTop: 13, paddingHorizontal: 8 },
  avatar: { width: 36, height: 36, borderRadius: 18, backgroundColor: c.slate[800], alignItems: 'center', justifyContent: 'center' },
});
