// Applies the saved theme before the page paints, so dark mode never flashes white. It's a file,
// not inline code, so a Content-Security-Policy of script-src 'self' still allows it. Keep the key
// and logic in step with src/lib/theme.ts.
(function () {
  var choice = null;
  var accent = null;
  var custom = null;
  try {
    choice = window.localStorage.getItem("theme");
    accent = window.localStorage.getItem("accent");
    custom = JSON.parse(window.localStorage.getItem("accent-custom"));
  } catch {
    choice = null;
  }
  var dark =
    choice === "dark" ||
    (choice !== "light" &&
      window.matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
  // Gold is the default and needs no attribute. A custom color also needs its saved shades.
  var root = document.documentElement;
  if (["mono", "purple", "blue", "rose"].indexOf(accent) !== -1)
    root.dataset.accent = accent;
  var shades = {
    fill: "--custom-fill",
    on: "--custom-on",
    light: "--custom-light",
    dark: "--custom-dark",
    lightLine: "--custom-light-line",
    darkLine: "--custom-dark-line",
  };
  var isColor = function (key) {
    return custom && /^#[0-9a-f]{6}$/.test(custom[key]);
  };
  if (accent === "custom" && Object.keys(shades).every(isColor)) {
    Object.keys(shades).forEach(function (key) {
      root.style.setProperty(shades[key], custom[key]);
    });
    root.dataset.accent = "custom";
  }
})();
