import React from 'react';
import { ShieldCheck } from 'lucide-react';
import { Panel } from '../common/Panel';
import { DEMO } from '../../utils/demo';

/** What happens with the papers. The person reads this before they send them. */
export function PapersNote({ rejected, bvn }) {
  return (
    <>
      {rejected && (
        <p role="status" className="mb-5 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm leading-6 text-amber-900">
          Your last application was not approved. You can read the reason in your notifications, and then send it again.
        </p>
      )}
      <Panel className="mb-5 p-5">
        <h2 className="flex items-center gap-2 text-sm font-bold text-ink"><ShieldCheck size={17} className="text-green-700" /> What we do with your papers</h2>
        <ul className="mt-3 list-disc space-y-1.5 pl-5 text-xs leading-5 text-slate-600">
          <li>They are encrypted in our database.</li>
          <li>Only the owner of this bank and staff that the owner chose can open them, and each opening is recorded.</li>
          <li>The picture{bvn ? ', the video and your address' : ' and the video'} are deleted when we decide.{bvn && ' We keep only the last 4 digits of the BVN.'}</li>
          {DEMO && <li className="font-semibold text-ink">This is a demo, not a real bank. You do not need your real papers: any sample picture{bvn ? ' and a made-up BVN' : ''} will do.</li>}
        </ul>
      </Panel>
    </>
  );
}

export default PapersNote;
