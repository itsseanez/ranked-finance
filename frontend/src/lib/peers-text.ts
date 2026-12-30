/** UI text for the peer comparison, shared by the Ranks page and the Reports header. */

/** Age bands as they read inside a sentence; the server's keys. */
export const ageBands: Record<string, string> = {
  under_35: "under 35",
  "35_44": "35–44",
  "45_54": "45–54",
  "55_64": "55–64",
  "65_74": "65–74",
  "75_plus": "75 and over",
};

/** Household types as they read inside a sentence; the server's keys. */
export const householdTypes: Record<string, string> = {
  couple: "couples",
  single_male: "single men",
  single_female: "single women",
  single: "singles",
  all: "all households",
};

/** Household types for someone living with parents: adults, not households. */
export const personTypes: Record<string, string> = {
  single_male: "single men",
  single_female: "single women",
  single: "single adults",
  all: "adults",
};

/** "about 1 in 21 U.S. households"; a percent keeps "of all U.S. households". */
const whoOf = (amount: string, group: string) =>
  /^(?:about|fewer than) 1 in/.test(amount)
    ? group.replace(/^all /, "")
    : group;

/** "about 1 in 21 U.S. households hold Legend". */
const holds = (amount: string, group: string, rank: string) =>
  `${amount} ${whoOf(amount, group)} hold ${rank}`;

export const peersText = {
  /** 5C's one line for a Canadian household, wherever a comparison would show. */
  usOnly:
    "Comparisons with other households cover the U.S. only for now, so they don't show here yet.",
  allHouseholds: "all U.S. households",
  allAdultsWithParents: "U.S. adults living with parents",
  withParents: "living with parents",
  /** Before the group's chips on Reports' Compare tab and the Ranks page. */
  comparedWith: "Compared with",
  /** "about 1 in 5" or "about 83%". */
  oneIn: (n: number) => `about 1 in ${n.toLocaleString()}`,
  /** "fewer than 1 in 1,980", for an amount past what the survey supports. */
  fewerThanOneIn: (n: number) => `fewer than 1 in ${n.toLocaleString()}`,
  percentOf: (percent: number) => `about ${percent}% of`,
  /**
   * "about 1 in 5 couples 35–44 have saved 3 months of their expenses"; "about 1 in 5 of all U.S.
   * households…". `achieved` is what holding the rank means (rank-text's `achieved`).
   */
  /** After "You've saved …": "about 1 in 323 single men under 35 have done the same". */
  rarityDone: (amount: string, group: string) =>
    `${amount} ${/^about 1 in/.test(amount) && group.startsWith("all ") ? "of " : ""}${group} have done the same`,
  rarity: (amount: string, group: string, achieved: string) =>
    `${amount} ${/^about 1 in/.test(amount) && group.startsWith("all ") ? "of " : ""}${group} have ${achieved}`,
  /** Below the held rank's own bar: "about 1 in 21 U.S. households hold Legend". */
  rarityHolds: holds,
  /** "hold Silver or higher": a rank's figure counts everyone above it too. */
  orHigher: (rank: string) => `${rank} or higher`,
  /**
   * The banner's depth: "about 1 in 2,500 U.S. households hold Legend with 76 years or more".
   * `amount` is rarityAmount's ("fewer than 1 in …" included), `step` and `unit` depthFor's.
   */
  rarityDepth: (
    amount: string,
    group: string,
    rank: string,
    step: number,
    unit: "months" | "years",
  ) => {
    const saved = step === 1 && unit === "years" ? "a year" : `${step} ${unit}`;
    return `${holds(amount, group, rank)} with ${saved} or more`;
  },
  /**
   * After "You've saved …", while at risk: "about 1 in 49 singles under 35 who hold Silver or lower
   * have achieved this". Nothing is below Iron, so it reads "who hold Iron".
   */
  rarityAchieved: (
    amount: string,
    group: string,
    rank: string,
    lowest: boolean,
  ) =>
    `${amount} ${whoOf(amount, group)} who hold ${rank}${lowest ? "" : " or lower"} have achieved this`,
  /** How you compare's hero, under "You hold Gold": "About 1 in 5 couples 35–44 have reached Gold." */
  rarityLine: (sentence: string) =>
    `${sentence.charAt(0).toUpperCase()}${sentence.slice(1)}.`,
  /** The caption under a peer piece: "Household · last 12 months · shared accounts · Couples, 35–44". */
  caption: {
    flows: "last 12 months",
    today: "today",
    /** Flows over fewer than 12 complete months, annualized. */
    basedOn: (months: number) => `based on ${months} months`,
    household: "Household",
    shared: "shared accounts",
  },
  /** A standing sentence's leading words. */
  standing: {
    noDebt: "No debt",
    noAssets: "None yet",
    noRatio: "None",
    likePercent: (percent: number, group: string) =>
      `like ${percent}% of ${group}`,
    lessDebt: "Less debt than",
    lessAssets: "Less than",
    lessRatio: "Lower than",
    moreDebt: "More debt than",
    more: "More than",
    moreRatio: "Higher than",
    aboutPercent: (percent: number, group: string) =>
      `about ${percent}% of ${group}`,
  },
  /** The shared peer strip: "You $X" over the dot, captions under its ticks. */
  strip: {
    you: (amount?: string) => (amount ? `You ${amount}` : "You"),
    low: "10th",
    median: "Median",
    high: "90th",
    average: "Average",
    medianHolders: "Median (holders)",
    /**
     * The strip's figures in words, for screen readers: "You're at $292,605. The median is
     * $135,000, the 10th percentile is $4,800 and the 90th is $1,200,000."
     */
    words: {
      you: (amount: string) => `You're at ${amount}.`,
      figure: {
        median: "the median",
        average: "the average",
        medianHolders: "the median among those who have one",
      },
      is: (name: string, amount: string) => `${name} is ${amount}`,
      low: "the 10th percentile",
      high: "the 90th percentile",
      /** The 90th after the 10th: "the 10th percentile is $4,800 and the 90th is $1,200,000". */
      highAfterLow: "the 90th",
    },
  },
  /** Survey names in the sources line and the update notice. */
  sources: {
    SCF: "Survey of Consumer Finances",
    SIPP: "SIPP",
    CPS: "CPS",
    // The BLS runs the CE; it's cited by name wherever its figures are.
    CE: "BLS Consumer Expenditure Survey",
  } as Record<string, string>,
};
