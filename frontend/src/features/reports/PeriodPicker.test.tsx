import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, it, vi } from "vitest";
import { CURRENT_MONTH, type ShownPeriod } from "@/features/reports/period";
import { PeriodPicker } from "@/features/reports/PeriodPicker";

// The server's today and the dates it resolved for the current month.
const TODAY = "2026-12-22";

function Picker({
  start = CURRENT_MONTH,
  today = TODAY,
  error,
}: {
  start?: ShownPeriod;
  /** "" for no today yet (the first report was refused). */
  today?: string;
  error?: string;
}) {
  const [period, setPeriod] = useState<ShownPeriod>(start);
  // Like the page: the server's refusal clears once the period changes.
  const refused = period === start ? error : undefined;
  return (
    <PeriodPicker
      period={period}
      from={today ? "2026-12-01" : undefined}
      to={today || undefined}
      today={today || undefined}
      error={refused}
      onChange={setPeriod}
    />
  );
}

const label = () => screen.getByTestId("period-label");

describe("PeriodPicker", () => {
  it("nextIsDisabledOnTheCurrentPeriod", () => {
    render(<Picker />);

    expect(label()).toHaveTextContent("December 2026");
    expect(screen.getByRole("radio", { name: "Month" })).toBeChecked();
    expect(screen.getByRole("button", { name: "Next month" })).toBeDisabled();
    expect(
      screen.getByRole("button", { name: "Previous month" }),
    ).toBeEnabled();
  });

  it("previousThenNextRoundTrips", async () => {
    render(<Picker />);

    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    expect(label()).toHaveTextContent("November 2026");
    expect(screen.getByRole("button", { name: "Next month" })).toBeEnabled();

    await userEvent.click(screen.getByRole("button", { name: "Next month" }));
    expect(label()).toHaveTextContent("December 2026");
    expect(screen.getByRole("button", { name: "Next month" })).toBeDisabled();
  });

  it("labelsEachUnitAndNamesItsArrows", async () => {
    render(<Picker />);

    await userEvent.click(screen.getByRole("radio", { name: "Quarter" }));
    expect(label()).toHaveTextContent("Q4 2026");
    await userEvent.click(
      screen.getByRole("button", { name: "Previous quarter" }),
    );
    expect(label()).toHaveTextContent("Q3 2026");

    await userEvent.click(screen.getByRole("radio", { name: "Year" }));
    expect(label()).toHaveTextContent("2026");
    await userEvent.click(
      screen.getByRole("button", { name: "Previous year" }),
    );
    expect(label()).toHaveTextContent("2025");
    expect(screen.getByRole("button", { name: "Next year" })).toBeEnabled();
  });

  it("customShowsTheDatesInlineAndHidesTheArrows", async () => {
    render(<Picker />);

    await userEvent.click(screen.getByRole("button", { name: "Custom…" }));

    // The two dates are the range; no chip repeats them.
    expect(screen.queryByTestId("period-label")).not.toBeInTheDocument();
    expect(screen.getByLabelText("From")).toHaveValue("2026-12-01");
    expect(screen.getByLabelText("To")).toHaveValue(TODAY);
    expect(
      screen.queryByRole("button", { name: "Previous month" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Next month" }),
    ).not.toBeInTheDocument();
    for (const unit of ["Month", "Quarter", "Year"]) {
      expect(screen.getByRole("radio", { name: unit })).not.toBeChecked();
    }
    expect(screen.getByLabelText("From")).toHaveValue("2026-12-01");
    expect(screen.getByLabelText("To")).toHaveValue(TODAY);
  });

  it("clearingCustomDatesReturnsToTheCurrentMonth", async () => {
    render(
      <Picker
        start={{ kind: "custom", from: "2026-03-01", to: "2026-03-31" }}
      />,
    );
    expect(screen.getByLabelText("From")).toHaveValue("2026-03-01");

    await userEvent.click(
      screen.getByRole("button", { name: "Clear custom dates" }),
    );

    expect(label()).toHaveTextContent("December 2026");
    expect(screen.getByRole("radio", { name: "Month" })).toBeChecked();
    expect(screen.getByRole("button", { name: "Next month" })).toBeDisabled();
    expect(screen.queryByLabelText("From")).not.toBeInTheDocument();
  });

  it("announcesEveryChangeFromOneLiveRegion", async () => {
    render(<Picker />);
    const live = screen.getByTestId("period-live");
    expect(live).toHaveAttribute("aria-live", "polite");
    expect(live).toHaveTextContent("December 2026");

    await userEvent.click(screen.getByRole("button", { name: "Custom…" }));
    expect(screen.getByTestId("period-live")).toBe(live);
    expect(live).toHaveTextContent("Dec 1, 2026 – Dec 22, 2026");

    await userEvent.click(
      screen.getByRole("button", { name: "Clear custom dates" }),
    );
    expect(screen.getByTestId("period-live")).toBe(live);
    expect(live).toHaveTextContent("December 2026");
  });

  it("aPeriodAfterTodayFallsBackToTheCurrentMonth", async () => {
    render(<Picker start={{ kind: "period", unit: "month", at: "2099-05" }} />);

    await vi.waitFor(() => expect(label()).toHaveTextContent("December 2026"));
    expect(screen.getByRole("radio", { name: "Month" })).toBeChecked();
    expect(screen.getByRole("button", { name: "Next month" })).toBeDisabled();
  });

  it("aRefusedPeriodAlwaysOffersTheWayBack", async () => {
    // The first report was refused, so there is no today yet: the arrows and Custom… can't work.
    render(
      <Picker
        start={{ kind: "period", unit: "year", at: "2099" }}
        today=""
        error="Pick a start date on or before the end date, and no later than today."
      />,
    );
    expect(
      screen.getByRole("button", { name: "Previous year" }),
    ).toBeDisabled();

    await userEvent.click(
      screen.getByRole("button", { name: "Back to the current month" }),
    );

    expect(screen.getByRole("radio", { name: "Month" })).toBeChecked();
    expect(
      screen.queryByRole("button", { name: "Back to the current month" }),
    ).not.toBeInTheDocument();
  });
});
