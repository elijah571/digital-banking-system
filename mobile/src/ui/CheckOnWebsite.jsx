import { Linking, View } from 'react-native';
import { ArrowRight, Clock3, Fingerprint } from 'lucide-react-native';
import { DEMO, WEBSITE_URL } from '../config';
import { useCurrentUserQuery, useVerificationStatusQuery } from '../store/api';
import { c } from '../theme';
import { Badge, Button, Checks, Notice, PageHeader, Panel, T, Tile } from './kit';
import { Screen } from './shell';

/** The status of a check. The papers and the face video are sent on the website, also in the browser of the phone. */
export function CheckOnWebsite({ field, title, description, heading, text, verified, waiting, needs }) {
  const { data, isLoading, isError } = useVerificationStatusQuery();
  const { data: user } = useCurrentUserQuery();
  // Everybody can use the demo logins, so their papers would be open to everybody.
  const shared = DEMO && /@demo\.elipay\.example$/i.test(user?.email || '');
  const status = data?.[field];
  const over = status === 'VERIFIED' || status === 'PENDING_REVIEW';
  return (
    <Screen>
      <PageHeader title={title} description={description} />
      {isError && <Notice style={{ marginBottom: 14 }}>The status could not be loaded. Pull the page down to try again.</Notice>}
      {over ? (
        <Panel style={{ padding: 24, alignItems: 'center' }}>
          <Tile icon={Clock3} size={56} />
          <View style={{ marginTop: 14 }}><Badge text={status} /></View>
          <T size={18} w={700} style={{ marginTop: 10, textAlign: 'center' }}>{status === 'VERIFIED' ? verified : waiting}</T>
          {status !== 'VERIFIED' && <T color={c.slate[500]} style={{ marginTop: 6, textAlign: 'center' }}>Our staff will check your papers. We tell you the result here and by email.</T>}
        </Panel>
      ) : (
        <>
          <Panel dark style={{ padding: 20, marginBottom: 14 }}>
            <View style={{ flexDirection: 'row', gap: 12 }}>
              <Tile icon={Fingerprint} bg={c.brand} color={c.ink} />
              <View style={{ flex: 1, gap: 8 }}>
                <T size={15} w={700} color={c.white}>{heading}</T>
                <T color={c.slate[300]}>{text}</T>
                {!isLoading && <Badge tone={status === 'REJECTED' ? 'red' : 'gold'} text={status === 'REJECTED' ? 'Not accepted' : 'Action needed'} />}
              </View>
            </View>
          </Panel>
          <Panel style={{ padding: 18 }}>
            <T size={15} w={700}>What you need</T>
            <Checks items={needs} />
            {status === 'REJECTED' && <Notice kind="amber" style={{ marginTop: 16 }}>Your last application was not approved. The reason is in your notifications.</Notice>}
            <Notice kind={shared ? 'amber' : 'gold'} style={{ marginVertical: 16 }}>
              {shared ? 'Everybody can use this login, so it cannot send identity papers. Sign up with your own email to try this.'
                : `You finish this step on the website: sign in there, send a picture and record a short face video.${DEMO ? ' This is a demo, so any sample picture will do.' : ''}`}
            </Notice>
            {!shared && <Button title="Continue on the website" after={ArrowRight} onPress={() => Linking.openURL(WEBSITE_URL)} />}
          </Panel>
        </>
      )}
    </Screen>
  );
}
