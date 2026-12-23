import {
  ChevronLeft,
  House,
  Landmark,
  UserRound,
  Wallet,
  type LucideIcon,
} from "lucide-react";
import { useId } from "react";
import { Link, NavLink, Outlet, useMatch } from "react-router";
import { text } from "@/app/pages/text";
import { SidePanelContent } from "@/app/shell/SidePanel";
import { useMediaQuery } from "@/lib/use-media-query";

type Section = { to: string; label: string; icon: LucideIcon };
type Group = { heading: string; sections: Section[] };

/** Settings' sections, under section headings. Only sections with content are listed. */
const groups: Group[] = [
  {
    heading: text.settings.general,
    sections: [
      { to: "/settings/accounts", label: text.settings.accounts, icon: Wallet },
      {
        to: "/settings/institutions",
        label: text.settings.institutions,
        icon: Landmark,
      },
      {
        to: "/settings/household",
        label: text.settings.household,
        icon: House,
      },
    ],
  },
  {
    heading: text.settings.you,
    sections: [
      {
        to: "/settings/profile",
        label: text.settings.profile,
        icon: UserRound,
      },
    ],
  },
];

function SectionGroup({ heading, sections }: Group) {
  const headingId = useId();
  return (
    <div>
      <h2
        id={headingId}
        className="px-3 pb-2 text-xs font-semibold tracking-wide text-ink/70 uppercase"
      >
        {heading}
      </h2>
      <ul aria-labelledby={headingId} className="flex flex-col gap-1">
        {sections.map(({ to, label, icon: Icon }) => (
          <li key={to}>
            <NavLink
              to={to}
              className={({ isActive }) =>
                `flex h-11 items-center gap-3 rounded-xl px-3 text-[15px] hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent ${
                  isActive ? "bg-accent-tint font-semibold text-accent" : ""
                }`
              }
            >
              <Icon className="size-5" aria-hidden />
              {label}
            </NavLink>
          </li>
        ))}
      </ul>
    </div>
  );
}

/**
 * Settings' section list: the side panel's content inside Settings, and the `/settings` page on a
 * phone. It renders in the shell's tree, so it reads only the router (NavLink marks the current
 * section with `aria-current="page"`), never anything SettingsLayout provides.
 */
export function SettingsSections() {
  return (
    <nav
      aria-label={text.settings.sectionsLabel}
      className="flex flex-col gap-5 px-3 py-4"
    >
      {groups.map((group) => (
        <SectionGroup key={group.heading} {...group} />
      ))}
    </nav>
  );
}

// One element for the life of the app: SidePanelContent re-registers when its children change, so
// a fresh element on every render of the layout would hand the shell new content each time.
const sections = <SettingsSections />;

/**
 * The `/settings` layout route: puts the section list in the shell's side panel (in place of the
 * accounts panel) and renders the chosen section. On a phone, each section starts with a Back link
 * to the list at `/settings`.
 */
export function SettingsLayout() {
  const isDesktop = useMediaQuery("(min-width: 900px)");
  const atList = useMatch("/settings") != null;
  return (
    <>
      <SidePanelContent label={text.settings.panelLabel}>
        {sections}
      </SidePanelContent>
      {!isDesktop && !atList && (
        <Link
          to="/settings"
          aria-label={text.settings.backLabel}
          className="mb-3 inline-flex items-center gap-1 rounded-lg text-[15px] font-medium text-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        >
          <ChevronLeft className="size-4" aria-hidden />
          {text.settings.back}
        </Link>
      )}
      <Outlet />
    </>
  );
}
