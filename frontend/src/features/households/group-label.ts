import type { AboutYou } from "@/features/households/api";
import { text } from "@/features/households/text";

// A local stand-in until the peers work moves the group label to lib/peers.ts (Task 10).

const g = text.profile.groups;

type Band = keyof typeof g.bands;

/** The SCF's standard age bands (spec, Age bands). */
function band(age: number): Band {
  if (age < 35) return "under35";
  if (age < 45) return "35-44";
  if (age < 55) return "45-54";
  if (age < 65) return "55-64";
  if (age < 75) return "65-74";
  return "75plus";
}

/** This year in the given IANA zone (the household's), or the browser's when there's none. */
export function yearIn(timeZone: string | null | undefined, now = new Date()) {
  return Number(
    new Intl.DateTimeFormat("en-US", {
      year: "numeric",
      timeZone: timeZone ?? undefined,
    }).format(now),
  );
}

/**
 * The group a household is compared with when this person is its reference person: "Couples,
 * 35–44", "Single women, under 35", or "All U.S. households" without a birth year. Sex matters only
 * for singles; "prefer not to say" uses singles of both sexes. The server's group can still fall
 * back further when a group is too small.
 */
export function groupLabel(about: AboutYou, thisYear: number): string {
  if (about.birthYear == null) return g.all;
  const ages = g.bands[band(thisYear - about.birthYear)];
  if (about.livingSituation === "partner")
    return g.label(g.couples, ages, false);
  const who =
    about.sex === "male"
      ? g.singleMen
      : about.sex === "female"
        ? g.singleWomen
        : g.singles;
  return g.label(who, ages, about.livingSituation === "parents");
}
