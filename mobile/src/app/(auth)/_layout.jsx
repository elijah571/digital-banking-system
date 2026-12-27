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
        <Stack.Screen name="register" />
        <Stack.Screen name="verify-email" />
        {/* The demo resets no passwords, because its inboxes are not private. */}
        <Stack.Protected guard={!DEMO}>
          <Stack.Screen name="forgot-password" />
        </Stack.Protected>
      </Stack>
    </View>
  );
}
