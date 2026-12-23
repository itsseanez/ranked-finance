/** The shell's own words: the profile menu (rail and phone menu) and the phone bar's Ask button. */
export const shellText = {
  openAccountMenu: (unread: number) =>
    unread > 0
      ? `Open account menu, ${unread} unread notifications`
      : "Open account menu",
  accountMenu: "Account menu",
  notifications: "Notifications",
  notificationsUnread: (unread: number) => `, ${unread} unread`,
  settings: "Settings",
  theme: "Theme",
  signOut: "Sign out",
  signingOut: "Signing out…",
  ask: "Ask",
};
