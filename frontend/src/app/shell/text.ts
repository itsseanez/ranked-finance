/** The shell's own words: the profile menu (rail and phone menu). */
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
};
