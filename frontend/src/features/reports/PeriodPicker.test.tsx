import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, it } from "vitest";
import { CURRENT_MONTH, type Period } from "@/features/reports/period";
import { PeriodPicker } from "@/features/reports/PeriodPicker";

// The server's today and the dates it resolved for the current month.
const TODAY = "2026-12-22";

function Picker({ start = CURRENT_MONTH }: { start?: Period }) {
  const [period, setPeriod] = useState<Period>(start);
  return (
    <PeriodPicker
      period={period}
      from="2026-12-01"
      to={TODAY}
      today={TODAY}
      onChange={setPeriod}
    />
  );
}

const label = () => screen.getByTestId("period-label");

describe("PeriodPicker", () => {
  it("nextIsDisabledOnTheCurrentPeriod", () => {
    render(<Picker />);

    expect(label()).toHaveTextContent("December 2026");
    expect(label()).toHaveAttribute("aria-live", "polite");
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

  it("customShowsTheChipAndHidesTheArrows", async () => {
    render(<Picker />);

    await userEvent.click(screen.getByRole("button", { name: "Custom…" }));

    expect(label()).toHaveTextContent("Dec 1, 2026 – Dec 22, 2026");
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

  it("clearingTheChipReturnsToTheCurrentMonth", async () => {
    render(
      <Picker
        start={{ kind: "custom", from: "2026-03-01", to: "2026-03-31" }}
      />,
    );
    expect(label()).toHaveTextContent("Mar 1, 2026 – Mar 31, 2026");

    await userEvent.click(
      screen.getByRole("button", { name: "Clear custom dates" }),
    );

    expect(label()).toHaveTextContent("December 2026");
    expect(screen.getByRole("radio", { name: "Month" })).toBeChecked();
    expect(screen.getByRole("button", { name: "Next month" })).toBeDisabled();
    expect(screen.queryByLabelText("From")).not.toBeInTheDocument();
  });
});
