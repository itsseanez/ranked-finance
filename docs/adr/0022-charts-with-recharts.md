# 0022. Charts with Recharts

- **Status:** Accepted
- **Date:** 2026-12-06

## Context

Home draws net worth over time, and Ranks and Plan will draw more lines and bars later. The app needs a chart library that fits React, has a license compatible with AGPL-3.0, and stays small enough for the 1 GB / 500 ms targets. Every chart must also be usable without seeing it: a data table behind it, keyboard scrubbing, and color never the only signal.

Options considered:

- **Recharts.** Declarative React components (`LineChart`, `Line`, `ReferenceDot`), MIT, supports React 19 (peer range `^19.0.0`), and the line, a marker and a reference line cover everything Home needs.
- **Visx.** Low-level, MIT, and flexible, but we would assemble scales, axes, and layout ourselves for every chart.
- **Chart.js.** MIT and mature, but it draws to a canvas that React doesn't own, so the marker, readout, and theming need imperative glue and the canvas is opaque to assistive technology.
- **Hand-built SVG.** No dependency, but responsive sizing, hover mapping, and curve smoothing are ours to write and keep correct for each chart.

## Decision

Use Recharts, pinned to exact version 3.11.0 (published 2026-11-17, more than two weeks before adoption, so it has had time to surface bad releases; 3.11.1 was too new). License checked: MIT. Its peer dependencies include React 19. Recharts draws only the line and the marker; it is never the only way to read the data.

The accessibility layer is ours, built in each chart component:

- A table of every point (date, value), visually hidden and reachable by screen readers, with a "Show as table" toggle.
- The chart is a focusable `slider`: Left and Right move one point, Home and End jump to the ends, and the shown value sits in an `aria-live="polite"` region.
- Recharts' own `accessibilityLayer` is turned off so there is one focus stop, not two.

## Consequences

Charts are quick to build and match the mockups. Each new chart must bring its own table and keyboard handling, so a shared helper should be extracted when a second chart appears. Recharts adds roughly 300 kB (minified) to the bundle; if that matters, load chart code with a dynamic `import()`. Recharts measures its container with `ResizeObserver`, which jsdom lacks, so tests stub it and assert on the table and readout rather than the drawing. Pinning the version means upgrades are deliberate.
