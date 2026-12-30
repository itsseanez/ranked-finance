/** UI text for customizing a page's cards (Home and the Reports tabs). */
export const customizePanelText = {
  button: "Customize",
  title: (page: string) => `Customize ${page}`,
  cards: "Cards",
  moveUp: (name: string) => `Move ${name} up`,
  moveDown: (name: string) => `Move ${name} down`,
  show: (name: string) => `Show ${name}`,
  reset: "Reset layout",
  done: "Done",
  saveFailed: "Your layout couldn't be saved.",
  retry: "Retry",
  /** Read out by screen readers after each change. */
  announce: {
    moved: (name: string, position: number, total: number) =>
      `${name} moved to position ${position} of ${total}`,
    hidden: (name: string) => `${name} hidden`,
    shown: (name: string) => `${name} shown`,
    reset: "Layout reset to default",
  },
};
