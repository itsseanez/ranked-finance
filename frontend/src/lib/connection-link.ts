/**
 * Where a bank connection's card sits on the Settings page (Institutions). The rank warning links
 * there, and the card scrolls itself into view and takes focus when the page opens on its anchor.
 */
export const connectionAnchor = (connectionId: string | undefined) =>
  `connection-${connectionId ?? ""}`;

export const connectionHref = (connectionId: string | undefined) =>
  `/settings#${connectionAnchor(connectionId)}`;
