import { X } from "lucide-react";
import { useEffect, useState } from "react";
import { text } from "@/features/ranks/text";
import { groupChip, type PeersView } from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

const GROUP_KEY = "peer-group-last";
const noticeKey = (source: string, year: number) =>
  `peer-notice-dismissed:${source}-${year}`;

/** localStorage can throw (private windows, blocked storage); the page works without it. */
function read(key: string): string | null {
  try {
    return window.localStorage.getItem(key);
  } catch {
    return null;
  }
}
function write(key: string, value: string) {
  try {
    window.localStorage.setItem(key, value);
  } catch {
    // Nothing to remember; the notice simply shows again next time.
  }
}

/** The groups the page used, as one string to compare with the last visit's. */
const usedGroups = (peers: PeersView) =>
  JSON.stringify({
    rankShares: peers.rankShares?.group ?? null,
    netWorth: peers.netWorth?.group ?? null,
    income: peers.income?.group ?? null,
  });

/** "Comparison data updated to the 2026 SIPP…", until this viewer dismisses it. */
function UpdateNotice({ peers }: { peers: PeersView }) {
  const notice = peers.notice;
  const key = notice
    ? noticeKey(notice.source ?? "", notice.surveyYear ?? 0)
    : null;
  const [dismissed, setDismissed] = useState(() =>
    key ? read(key) != null : true,
  );
  if (!notice || !key || dismissed) return null;
  const survey = text.sources.survey(
    notice.surveyYear ?? 0,
    peersText.sources[notice.source ?? ""] ?? notice.source ?? "",
  );
  return (
    <div className="flex items-start gap-3 rounded-xl border border-line bg-card p-4 text-sm">
      <p className="flex-1">{text.notices.updated(survey)}</p>
      <button
        type="button"
        aria-label={text.notices.dismissLabel}
        title={text.notices.dismiss}
        className="-m-1 rounded p-1 text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        onClick={() => {
          write(key, new Date().toISOString());
          setDismissed(true);
        }}
      >
        <X className="size-4" aria-hidden />
      </button>
    </div>
  );
}

/**
 * "Your comparison group is now Couples, 35–44." Shown once, when the groups used differ from the
 * ones this browser last showed (the reference person changed, About you was edited, an age band
 * rolled over, a fallback started or ended). The first visit only remembers them.
 */
function GroupChange({ peers }: { peers: PeersView }) {
  // What this browser showed last time, read once when the page opens.
  const [last] = useState(() => read(GROUP_KEY));
  const current = usedGroups(peers);
  useEffect(() => write(GROUP_KEY, current), [current]);
  const group = peers.rankShares?.group ?? peers.requested;
  if (last == null || last === current || !group) return null;
  return (
    <output className="block text-sm text-ink/70">
      {text.notices.groupChanged(groupChip(group))}
    </output>
  );
}

/** The data-update notice and the group-change line, for U.S. households only. */
export function PeerNotices({ peers }: { peers: PeersView }) {
  if (peers.usOnly) return null;
  return (
    <>
      <UpdateNotice
        key={`${peers.notice?.source}-${peers.notice?.surveyYear}`}
        peers={peers}
      />
      <GroupChange peers={peers} />
    </>
  );
}
