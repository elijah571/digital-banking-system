import { useCallback, useEffect } from 'react';
import { View } from 'react-native';
import { Stack } from 'expo-router';
import * as SplashScreen from 'expo-splash-screen';
import { StatusBar } from 'expo-status-bar';
import { useFonts } from 'expo-font';
import { Inter_400Regular } from '@expo-google-fonts/inter/400Regular';
import { Inter_500Medium } from '@expo-google-fonts/inter/500Medium';
import { Inter_600SemiBold } from '@expo-google-fonts/inter/600SemiBold';
import { Inter_700Bold } from '@expo-google-fonts/inter/700Bold';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { Provider, useDispatch, useSelector } from 'react-redux';
import { refreshSession } from '../session';
import { store } from '../store';
import { offline, signedIn, signedOut, starting } from '../store/auth';
import { c } from '../theme';
import { Brand, Button, T } from '../ui/kit';
import { ShellProvider } from '../ui/shell';

SplashScreen.preventAutoHideAsync();

export default function RootLayout() {
  const [fontsReady, fontError] = useFonts({ Inter_400Regular, Inter_500Medium, Inter_600SemiBold, Inter_700Bold });
  if (!fontsReady && !fontError) return null;
  return (
    <Provider store={store}>
      <SafeAreaProvider>
        <StatusBar style="dark" />
        <Session />
      </SafeAreaProvider>
    </Provider>
  );
}

function Session() {
  const dispatch = useDispatch();
  const status = useSelector((state) => state.auth.status);

  // The app was opened: an earlier login may still be valid.
  const restore = useCallback(async () => {
    dispatch(starting());
    try {
      const token = await refreshSession();
      dispatch(token ? signedIn(token) : signedOut());
    } catch {
      dispatch(offline());
    }
  }, [dispatch]);

  useEffect(() => { restore(); }, [restore]);
  useEffect(() => { if (status !== 'starting') SplashScreen.hideAsync(); }, [status]);

  if (status === 'starting') return <View style={{ flex: 1, backgroundColor: c.ink }} />;
  if (status === 'offline') return <Offline onRetry={restore} />;
  return (
    <ShellProvider>
      <Stack screenOptions={{ headerShown: false, contentStyle: { backgroundColor: c.canvas } }}>
        <Stack.Protected guard={status === 'in'}><Stack.Screen name="(bank)" /></Stack.Protected>
        <Stack.Protected guard={status !== 'in'}><Stack.Screen name="(auth)" /></Stack.Protected>
      </Stack>
    </ShellProvider>
  );
}

function Offline({ onRetry }) {
  return (
    <View style={{ flex: 1, backgroundColor: c.ink, alignItems: 'center', justifyContent: 'center', padding: 30 }}>
      <StatusBar style="light" />
      <Brand compact />
      <T size={20} w={700} color={c.white} style={{ marginTop: 20 }}>We cannot reach the bank</T>
      <T size={14} color={c.slate[300]} style={{ marginTop: 8, marginBottom: 22, textAlign: 'center' }}>Check your internet connection and try again. You are still signed in.</T>
      <Button title="Try again" onPress={onRetry} />
    </View>
  );
}
