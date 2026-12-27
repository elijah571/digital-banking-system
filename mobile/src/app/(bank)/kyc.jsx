import { CheckOnWebsite } from '../../ui/CheckOnWebsite';

export default function IdentityVerification() {
  return (
    <CheckOnWebsite field="identityStatus" title="Identity verification" description="An identity document and a short face video, checked by our staff."
      heading="Document & face verification" text="Show a government-issued ID and follow the smile, left and right prompts on video."
      verified="Identity check complete" waiting="Identity check submitted"
      needs={['An unexpired government-issued document', 'All corners and text clear and easy to read', 'A device with a camera']} />
  );
}
