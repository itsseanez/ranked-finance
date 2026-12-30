// Applies the saved theme before the page paints, so dark mode never flashes white. It's a file,
// not inline code, so a Content-Security-Policy of script-src 'self' still allows it. Keep the key
// and logic in step with src/lib/theme.ts.
(function () {
  var choice = null;
  var accent = null;
  var rank = null;
  try {
    choice = window.localStorage.getItem("theme");
    accent = window.localStorage.getItem("accent");
    rank = window.localStorage.getItem("accent-rank");
  } catch {
    choice = null;
  }
  var dark =
    choice === "dark" ||
    (choice !== "light" &&
      window.matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
  // A theme, or one rank's own color ("rank-silver"). Anything else is "rank", the default: the rank
  // last seen in this browser (the app corrects it if the rank has changed since), or none, which is
  // gold, until one has been.
  if (/^(mono|purple|blue|rose|rank-[a-z]+)$/.test(accent || ""))
    document.documentElement.dataset.accent = accent;
  else if (rank) document.documentElement.dataset.accent = "rank-" + rank;
})();
