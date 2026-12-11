import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ThemeToggle } from "@/components/ThemeToggle";

beforeEach(() => {
  localStorage.clear();
  delete document.documentElement.dataset.theme;
  vi.stubGlobal("matchMedia", () => ({
    matches: false,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("ThemeToggle", () => {
  it("choosingDarkAppliesAndSavesIt", async () => {
    render(<ThemeToggle />);

    expect(screen.getByRole("radio", { name: "Match system" })).toBeChecked();

    await userEvent.click(screen.getByRole("radio", { name: "Dark" }));

    expect(screen.getByRole("radio", { name: "Dark" })).toBeChecked();
    expect(document.documentElement.dataset.theme).toBe("dark");
    expect(localStorage.getItem("theme")).toBe("dark");
  });

  it("theCompactButtonCyclesThroughTheThree", async () => {
    render(<ThemeToggle compact />);

    const button = screen.getByRole("button", {
      name: "Theme: Match system. Change theme",
    });
    await userEvent.click(button);
    expect(document.documentElement.dataset.theme).toBe("light");
    expect(button).toHaveAccessibleName("Theme: Light. Change theme");

    await userEvent.click(button);
    expect(document.documentElement.dataset.theme).toBe("dark");

    await userEvent.click(button);
    expect(button).toHaveAccessibleName("Theme: Match system. Change theme");
  });
});
