import { CheckOnWebsite } from '../../ui/CheckOnWebsite';

export default function AccountUpgrade() {
  return (
    <CheckOnWebsite field="accountUpgradeStatus" title="Upgrade your account" description="Get a higher daily limit after our staff check your details."
      heading="Daily transfer limit of ₦5,000,000.00" text="All your savings and current accounts are upgraded together."
      verified="Account upgrade active" waiting="Account upgrade submitted"
      needs={['Your 11-digit BVN', 'A proof of address, such as a utility bill', 'A short face video']} />
  );
}
