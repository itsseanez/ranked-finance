import { fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { NetWorthChart } from "@/features/home/NetWorthChart";
import { formatDate, formatMoney } from "@/lib/money";

// jsdom has no layout, so Recharts' ResponsiveContainer measures 0 x 0 and draws nothing. The table,
// readout and keyboard handling don't depend on the drawing, which is what these tests cover.
vi.stubGlobal(
  "ResizeObserver",
  class {
    observe() {}
    unobserve() {}
    disconnect() {}
  },
);

const points = [
  { date: "2026-11-15", value: "17000.00", derived: true },
  { date: "2026-11-16", value: "18100.50", derived: false },
  { date: "2026-11-17", value: "18240.00", derived: false },
];

const renderChart = () =>
  render(
    <NetWorthChart
      points={points}
      range="30d"
      currency="USD"
      onRangeChange={() => {}}
    />,
  );

describe("NetWorthChart", () => {
  it("rendersADataTableOfEveryPoint", () => {
    renderChart();
    const table = screen.getByRole("table");
    const rows = within(table).getAllByRole("row").slice(1); // skip the header row
    expect(rows).toHaveLength(3);
    points.forEach((point, i) => {
      const cells = within(rows[i]).getAllByRole("cell");
      expect(cells[0]).toHaveTextContent(formatDate(point.date));
      expect(cells[1]).toHaveTextContent(formatMoney(point.value, "USD"));
    });
  });

  it("arrowKeysMoveTheReadout", async () => {
    const user = userEvent.setup();
    renderChart();
    await user.click(screen.getByRole("slider"));
    await user.keyboard("{End}{ArrowLeft}");
    const live = screen.getByRole("status");
    expect(live).toHaveTextContent(formatMoney("18100.50", "USD"));
    expect(live).toHaveTextContent(formatDate("2026-11-16"));
  });

  it("homeAndEndJumpToTheEnds", async () => {
    const user = userEvent.setup();
    renderChart();
    await user.click(screen.getByRole("slider"));
    await user.keyboard("{Home}");
    const live = screen.getByRole("status");
    expect(live).toHaveTextContent(formatMoney("17000.00", "USD"));
    expect(live).toHaveTextContent("worked out from transactions");
  });

  it("aScrollThatStartsOnTheChartLeavesTheReadoutAlone", () => {
    renderChart();
    const live = screen.getByRole("status");
    const before = live.textContent;
    const slider = screen.getByRole("slider");

    // A finger lands on the chart, then the browser takes the gesture as a vertical scroll.
    fireEvent.pointerDown(slider, { pointerType: "touch", clientX: 0 });
    fireEvent.pointerCancel(slider, { pointerType: "touch" });

    expect(live.textContent).toBe(before);
  });

  it("aHorizontalFingerDragScrubs", () => {
    renderChart();
    const slider = screen.getByRole("slider");
    fireEvent.pointerDown(slider, { pointerType: "touch", clientX: 0 });
    fireEvent.pointerMove(slider, { pointerType: "touch", clientX: 0 });

    // jsdom has no layout (width 0), so any x clamps to the first point.
    expect(screen.getByRole("status")).toHaveTextContent(
      formatMoney("17000.00", "USD"),
    );
  });
});
