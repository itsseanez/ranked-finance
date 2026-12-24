/** UI text for households: the switcher, the new-household dialog, invites, and Settings. */

type Role = "admin" | "member" | "guest";

const roleNames: Record<Role, string> = {
  admin: "Admin",
  member: "Member",
  guest: "Guest",
};

/** A role inside a sentence: "invited you as a member". */
const roleWithArticle: Record<Role, string> = {
  admin: "an admin",
  member: "a member",
  guest: "a guest",
};

export const text = {
  roles: roleNames,
  roleHints: {
    admin: "Everything, plus people, invites, and household settings.",
    member: "Sees and edits the household's money. Can own private accounts.",
    guest: "Sees the household's money, read-only.",
  } satisfies Record<Role, string>,
  switcher: {
    /** The button's accessible name: what it does and which household is current. */
    buttonLabel: (name: string) => `Household: ${name}. Switch household`,
    menuLabel: "Households",
    newHousehold: "New household",
    switchFailed: "Couldn't switch households. Try again.",
  },
  notice: {
    accessEnded: (lost: string, now: string | null) =>
      now
        ? `You're no longer a member of ${lost}. You're now in ${now}.`
        : `You're no longer a member of ${lost}.`,
    dismiss: "Dismiss",
  },
  newHousehold: {
    title: "New household",
    nameLabel: "Name",
    defaultName: (displayName: string) => `${displayName}'s household`,
    currencyLabel: "Home currency",
    currencyHint:
      "Set once. Accounts in other currencies don't count toward its totals yet.",
    currencies: { USD: "US dollar (USD)", CAD: "Canadian dollar (CAD)" },
    timeZoneHint: (zone: string) =>
      `Dates use this browser's time zone, ${zone}. Admins can change it in Settings.`,
    create: "Create household",
    creating: "Creating…",
    cancel: "Cancel",
  },
  noHousehold: {
    title: "No household",
    body: "You're not in a household yet. Create one, or open an invite link.",
    create: "Create a household",
    signOut: "Sign out",
  },
  invite: {
    title: "Join a household",
    /** Once the link checks out: "Join Rivera household". */
    joinTitle: (household: string) => `Join ${household}`,
    invitedBy: (inviter: string | null, role: Role) =>
      inviter
        ? `${inviter} invited you as ${roleWithArticle[role]}.`
        : `You've been invited as ${roleWithArticle[role]}.`,
    checking: "Checking your invite…",
    subtitle:
      "Enter your name and email, then create a passkey on this device.",
    nameLabel: "Your name",
    emailLabel: "Email",
    submit: "Continue",
    working: "Joining…",
    invalid: "This invite link isn't valid. Ask for a new one.",
    signInFirstTitle: "Sign in to join",
    signInFirst:
      "You already have a login with this email. Sign in with your passkey to join the household.",
    signIn: "Sign in with passkey",
    signedInAsOther: (email: string) =>
      `That passkey belongs to a different login. Sign in with the passkey for ${email}.`,
    signOutFirst: "Sign out first",
    signOutFirstBody:
      "You're signed in as someone else. Sign out, then join with your own login.",
    signOut: "Sign out",
    passkeyCancelled: "Passkey setup was cancelled. Try again.",
    signInCancelled: "Sign-in was cancelled. Try again.",
    unsupported:
      "This browser doesn't support passkeys. Try the latest Chrome, Safari, or Edge.",
    passkeyCreatedSignInFailed:
      "Your passkey is set up. Sign in with it to finish joining.",
    alreadyMember: "You're already a member of that household.",
    failed: "Couldn't join. Try again.",
    tryAgain: "Try again",
  },
  settings: {
    title: "Household",
    subtitle: "The household you're in now, and the people in it.",
    loading: "Loading your household…",
    detailsHeading: "Details",
    nameLabel: "Name",
    timeZoneLabel: "Time zone",
    timeZoneHint: "Spending dates and rank days follow this zone.",
    chooseTimeZone: "Choose a time zone",
    currencyLabel: "Home currency",
    currencyHint: "Set when the household was created.",
    countryLabel: "Country",
    countryHint: "Comparison data covers the U.S. only for now.",
    countries: { US: "United States", CA: "Canada" },
    referenceLabel: "Reference person",
    referenceHint:
      "Their About you decides which households yours is compared with. Until you choose, it's the admin who's been here longest.",
    save: "Save",
    saving: "Saving…",
    saved: "Saved.",
    /** The People section's heading: "Rivera household · 2 people". */
    peopleHeading: (household: string, count: number) =>
      `${household} · ${new Intl.NumberFormat().format(count)} ${
        // Pinned to English so the rule matches the English words beside it.
        new Intl.PluralRules("en-US").select(count) === "one"
          ? "person"
          : "people"
      }`,
    you: "You",
    roleFor: (name: string) => `Role for ${name}`,
    remove: "Remove",
    removeLabel: (name: string) => `Remove ${name}`,
    removeTitle: (name: string) => `Remove ${name}?`,
    removeBody: (name: string) =>
      `${name} loses access to this household. Shared accounts they own stay, and you become their owner. Their private accounts move to a new household of their own.`,
    removeConfirm: "Remove",
    guestTitle: (name: string) => `Make ${name} a guest?`,
    guestBody: (name: string) =>
      `${name} will see this household's money read-only. If they have private accounts here, they move to a new household of their own.`,
    guestConfirm: "Make guest",
    pending: "Pending",
    /** A pending invite with no name, by the role it offers. */
    invitedAs: {
      admin: "Invited admin",
      member: "Invited member",
      guest: "Invited guest",
    } satisfies Record<Role, string>,
    inviteDetail: (role: string, expires: string) => `${role} · ${expires}`,
    expires: (date: string) => `Expires ${date}`,
    copyLink: "Copy link",
    copyLinkLabel: (name: string) => `Copy link for ${name}`,
    copyLinkHint:
      "Copy link makes a new link for that invite. The old link stops working.",
    copiedOldStops: "Copied. The old link stops working.",
    copyFailedShowLink:
      "Couldn't copy. Copy this new link yourself; the old link stops working.",
    newLinkLabel: (name: string) => `New invite link for ${name}`,
    revoke: "Revoke",
    revokeLabel: (name: string) => `Revoke invite: ${name}`,
    householdsHeading: "Your households",
    current: "Current",
    switch: "Switch",
    switchLabel: (name: string) => `Switch to ${name}`,
    dangerHeading: "Danger zone",
    cancel: "Cancel",
  },
  inviteDialog: {
    open: "Invite someone",
    title: "Invite someone",
    roleLabel: "Role",
    nameLabel: "Name (optional)",
    nameHint: "Only you see this, in the list of pending invites.",
    create: "Create link",
    creating: "Creating…",
    linkLabel: "Invite link",
    copy: "Copy link",
    copied: "Copied",
    copyFailed: "Couldn't copy. Select the link and copy it yourself.",
    onceNote: "This link works once and expires in 3 days.",
    shownOnce: "It's shown only now. Send it to the person you're inviting.",
    done: "Done",
  },
  leave: {
    button: "Leave household",
    title: (name: string) => `Leave ${name}?`,
    body: "You lose access to this household. Shared accounts you own stay with it.",
    privateNote: "Your private accounts move to a new household of your own.",
    moveLabel: "Your private accounts",
    newHousehold: "Move them to a new household of your own",
    moveTo: (name: string) => `Move them to ${name}`,
    confirm: "Leave household",
    cancel: "Cancel",
  },
  deleteHousehold: {
    heading: "Delete household",
    explain:
      "You're the only one here. Deleting the household removes everything in it.",
    button: "Delete household",
    body: (name: string) =>
      `Delete ${name}? This permanently deletes its accounts, transactions, and history for everyone in it. This can't be undone.`,
    confirmLabel: (name: string) => `Type ${name} to confirm`,
    confirm: "Delete permanently",
    cancel: "Cancel",
  },
  profile: {
    title: "Profile",
    personalHeading: "Personal",
    personalSubtitle: "How you appear to the people in your households.",
    nameLabel: "Name",
    nameRequired: "Enter your name.",
    save: "Save",
    saving: "Saving…",
    saved: "Saved.",
    emailLabel: "Email",
    emailHint: "Your email is your passkey's user name.",
    addPhoto: "Upload photo",
    optional: "(optional)",
    changePhoto: "Change photo",
    removePhoto: "Remove photo",
    choosePhoto: "Choose a photo",
    uploading: "Uploading…",
    photoHint: "JPG, PNG, or WebP. Any size — it's shrunk on your device.",
    notAnImage: "That file isn't an image. Choose a JPG, PNG, or WebP photo.",
    cantOpenPhoto: "Couldn't open that photo. Choose a JPG, PNG, or WebP.",
    uploadFailed:
      "Couldn't upload the photo. Check your connection and try again.",
    photoUpdated: "Photo updated.",
    aboutHeading: "About you",
    aboutSubtitle:
      "Used to compare your household with similar ones. Only you see these; others in your households see only the group's name.",
    birthYearLabel: "Birth year",
    sexLabel: "Sex",
    sexes: {
      male: "Male",
      female: "Female",
      none: "Prefer not to say",
    },
    livingLabel: "Living situation",
    livingSituations: {
      none: "Not set",
      alone: "On my own",
      partner: "With a partner",
      parents: "With my parents",
      other: "With roommates",
    },
    /** The group this person's household would be compared with if they were its reference person. */
    groupLine: (group: string) =>
      `If you're the household's reference person, it's compared with: ${group}`,
    groups: {
      all: "All U.S. households",
      couples: "Couples",
      singleMen: "Single men",
      singleWomen: "Single women",
      singles: "Singles",
      bands: {
        under35: "under 35",
        "35-44": "35–44",
        "45-54": "45–54",
        "55-64": "55–64",
        "65-74": "65–74",
        "75plus": "75 and over",
      },
      /** "Couples, 35–44"; for someone living with parents, "Single men, under 35, living with parents". */
      label: (who: string, band: string, withParents: boolean) =>
        withParents
          ? `${who}, ${band}, living with parents`
          : `${who}, ${band}`,
    },
    passkeysHeading: "Passkeys",
    passkeysBody:
      "You sign in with a passkey. Add one on each device you use, so losing one never locks you out.",
    addPasskey: "Add a passkey",
    adding: "Adding…",
    added: "Passkey added.",
    signOutHeading: "Sign out",
    signOutBody: "Sign out on this device.",
    signOut: "Sign out",
  },
};
