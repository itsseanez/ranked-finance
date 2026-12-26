import { useId, type ReactNode } from "react";
import { card as cardStyle } from "@/components/styles";
import { peerPartShows } from "@/features/reports/peer-part";
import { text } from "@/features/reports/text";
import { hasFilters, type ReportParams } from "@/features/reports/url-state";
import { usePeers, type PeersView } from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

/** What the page knows about the household that decides whether a peer part may show. */
export type PeerContext = { alone: boolean; hasPrivateAccounts: boolean };

function Frame({
  heading,
  card,
  children,
}: {
  heading: string;
  card?: boolean;
  children: ReactNode;
}) {
  const headingId = useId();
  if (card)
    return (
      <section
        aria-labelledby={headingId}
        className={`${cardStyle} flex min-w-0 flex-col gap-4 p-5 sm:p-6 print:border-0 print:p-0`}
      >
        <h3 id={headingId} className="text-base font-semibold">
          {heading}
        </h3>
        {children}
      </section>
    );
  return (
    <div className="flex min-w-0 flex-col gap-4 border-t border-line pt-5">
      <h3 className="text-[15px] font-semibold">{heading}</h3>
      {children}
    </div>
  );
}

/**
 * The peer comparison inside Spending, Income vs spending, or Net worth. Peers compare the
 * household's shared accounts over their own window, so in Just me (unless that's the same money)
 * or with any filter it collapses to one line, and the section's numbers and the peer numbers never
 * describe different money side by side. Outside the Reports page (no `context`) it shows nothing.
 * `children` draws the comparison from the peers response, or returns null when there's none to
 * draw (another home currency, no figure), which leaves the part out.
 */
export function PeerPart({
  params,
  context,
  heading = text.peerPart.heading,
  card,
  children,
}: {
  params: ReportParams;
  context?: PeerContext;
  heading?: string;
  /** Draw it as its own card (Spending's last card) instead of a part under a divider. */
  card?: boolean;
  children: (peers: PeersView) => ReactNode;
}) {
  if (!context) return null;
  const shows = peerPartShows({
    scope: params.scope,
    alone: context.alone,
    hasPrivateAccounts: context.hasPrivateAccounts,
    hasFilters: hasFilters(params),
  });
  if (!shows)
    return (
      <Frame heading={heading} card={card}>
        <p className="text-sm text-ink/70">{text.peerPart.collapsed}</p>
      </Frame>
    );
  return (
    <PeerBody heading={heading} card={card}>
      {children}
    </PeerBody>
  );
}

/** Reads the peers response only when the part shows, so a filtered report asks for nothing. */
function PeerBody({
  heading,
  card,
  children,
}: {
  heading: string;
  card?: boolean;
  children: (peers: PeersView) => ReactNode;
}) {
  const peers = usePeers();
  const data = peers.data;
  if (peers.isPending)
    return (
      <Frame heading={heading} card={card}>
        <p className="text-sm text-ink/70">{text.compare.loading}</p>
      </Frame>
    );
  if (!data)
    return (
      <Frame heading={heading} card={card}>
        <p role="alert" className="text-sm text-warn">
          {text.compare.loadFailed}
        </p>
      </Frame>
    );
  if (data.usOnly)
    return (
      <Frame heading={heading} card={card}>
        <p className="text-sm text-ink/70">{peersText.usOnly}</p>
      </Frame>
    );
  const content = children(data);
  return content == null ? null : (
    <Frame heading={heading} card={card}>
      {content}
    </Frame>
  );
}
