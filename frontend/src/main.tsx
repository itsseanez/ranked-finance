import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "@/app/App";
import "@fontsource/sora/800.css";
import "@fontsource-variable/inter";
import "@/styles/theme.css";
import { watchSystemTheme } from "@/lib/theme";

// "Match system" follows the OS live on every screen (public/theme.js set the first paint).
watchSystemTheme();

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
