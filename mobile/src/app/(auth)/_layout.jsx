import { View } from 'react-native';
import { Stack } from 'expo-router';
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
        <Stack.Screen name="forgot-password" />
      </Stack>
    </View>
  );
}
