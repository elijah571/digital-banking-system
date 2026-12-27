import { View } from 'react-native';
import { Stack } from 'expo-router';
import { DEMO } from '../../config';
import { c } from '../../theme';
import { DemoBanner } from '../../ui/shell';

export default function AuthLayout() {
  return (
    <View style={{ flex: 1 }}>
      <DemoBanner />
      <Stack initialRouteName="login" screenOptions={{ headerShown: false, contentStyle: { backgroundColor: c.white } }}>
        <Stack.Screen name="login" />
        {/* The shared demo refuses sign-up and password changes, because everybody uses its logins. */}
        <Stack.Protected guard={!DEMO}>
          <Stack.Screen name="register" />
          <Stack.Screen name="forgot-password" />
        </Stack.Protected>
      </Stack>
    </View>
  );
}
