import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, it } from "vitest";
import { SegmentedControl } from "@/components/SegmentedControl";

function Picker() {
  const [value, setValue] = useState("ladder");
  return (
    <SegmentedControl
      legend="Ranks views"
      value={value}
      onChange={setValue}
      options={[
        { value: "ladder", label: "Ladder" },
        {
          value: "compare",
          label: "How you compare",
          note: "Coming later",
          disabled: true,
        },
        { value: "history", label: "History" },
      ]}
    />
  );
}

describe("SegmentedControl", () => {
  it("choosingAnOptionSelectsIt", async () => {
    render(<Picker />);
    expect(screen.getByRole("radio", { name: "Ladder" })).toBeChecked();

    await userEvent.click(screen.getByRole("radio", { name: "History" }));

    expect(screen.getByRole("radio", { name: "History" })).toBeChecked();
  });

  it("aDisabledOptionCantBeChosen", async () => {
    render(<Picker />);
    const compare = screen.getByRole("radio", { name: /How you compare/ });
    expect(compare).toBeDisabled();

    await userEvent.click(compare);

    expect(screen.getByRole("radio", { name: "Ladder" })).toBeChecked();
  });
});
