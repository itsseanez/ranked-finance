// Applies the saved theme before the page paints, so dark mode never flashes white. It's a file,
// not inline code, so a Content-Security-Policy of script-src 'self' still allows it. Keep the key
// and logic in step with src/lib/theme.ts.
(function () {
  var choice = null;
  try {
    choice = window.localStorage.getItem("theme");
  } catch {
    choice = null;
  }
  var dark =
    choice === "dark" ||
    (choice !== "light" &&
      window.matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
})();
