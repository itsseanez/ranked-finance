// Applies the saved theme before the page paints, so dark mode never flashes white. It's a file,
// not inline code, so a Content-Security-Policy of script-src 'self' still allows it. Keep the key
// and logic in step with src/lib/theme.ts.
(function () {
  var choice = null;
  var accent = null;
  try {
    choice = window.localStorage.getItem("theme");
    accent = window.localStorage.getItem("accent");
  } catch {
    choice = null;
  }
  var dark =
    choice === "dark" ||
    (choice !== "light" &&
      window.matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
  // Gold is the default and needs no attribute.
  if (["purple", "blue", "teal", "rose"].indexOf(accent) !== -1)
    document.documentElement.dataset.accent = accent;
})();
