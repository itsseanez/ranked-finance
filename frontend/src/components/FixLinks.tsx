import { Link } from "react-router";

/** One link to fix an at-risk rank, such as "Reconnect Chase". */
export type FixLink = { href: string; label: string; ariaLabel?: string };

/** Real router links (a plain `<a>` would reload the page) with visible focus. */
export function FixLinks({ links }: { links: FixLink[] }) {
  if (links.length === 0) return null;
  return (
    <ul className="mt-2 flex flex-wrap gap-x-4 gap-y-1 text-sm">
      {links.map((link) => (
        <li key={link.href}>
          <Link
            to={link.href}
            aria-label={link.ariaLabel}
            className="font-semibold text-accent underline hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            {link.label}
          </Link>
        </li>
      ))}
    </ul>
  );
}
