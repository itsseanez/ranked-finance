import { fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CategorySelect } from "@/components/CategorySelect";
import type { CategoryGroup } from "@/lib/categories";

const categories: CategoryGroup[] = [
  {
    key: "food",
    name: "Food and dining",
    categories: [
      { key: "food.groceries", name: "Groceries" },
      { key: "food.coffee", name: "Coffee" },
    ],
  },
  {
    key: "personal",
    name: "Personal care",
    categories: [{ key: "personal.care", name: "Personal care" }],
  },
  {
    key: "transport",
    name: "Transportation",
    categories: [{ key: "transport.gas", name: "Gas" }],
  },
];

function setup(props: { value?: string; disabled?: boolean } = {}) {
  const onChange = vi.fn();
  render(
    <>
      <CategorySelect
        aria-label="Category for Kroger"
        categories={categories}
        value={props.value ?? ""}
        placeholder="Uncategorized"
        disabled={props.disabled}
        onChange={onChange}
      />
      <button type="button">Next field</button>
    </>,
  );
  const trigger = screen.getByRole("button", { name: /^Category for Kroger/ });
  return { onChange, trigger, user: userEvent.setup() };
}

const itemNames = () =>
  screen.getAllByRole("menuitem").map((item) => item.textContent?.trim());

describe("CategorySelect", () => {
  it("shows the current category on the trigger", () => {
    const { trigger } = setup({ value: "food.coffee" });
    expect(trigger).toHaveTextContent("Coffee");
  });

  it("opens on the main categories only", async () => {
    const { trigger, user } = setup();
    await user.click(trigger);
    expect(itemNames()).toEqual([
      "Food and dining",
      "Personal care",
      "Transportation",
    ]);
    expect(screen.queryByText("Groceries")).not.toBeInTheDocument();
  });

  it("picks a group, then a subcategory", async () => {
    const { trigger, user, onChange } = setup();
    await user.click(trigger);
    await user.click(screen.getByRole("menuitem", { name: "Food and dining" }));
    await user.click(screen.getByRole("menuitem", { name: "Groceries" }));
    expect(onChange).toHaveBeenCalledOnce();
    expect(onChange).toHaveBeenCalledWith("food.groceries");
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
    expect(trigger).toHaveFocus();
  });

  it("picks a one-category group directly", async () => {
    const { trigger, user, onChange } = setup();
    await user.click(trigger);
    await user.click(screen.getByRole("menuitem", { name: "Personal care" }));
    expect(onChange).toHaveBeenCalledWith("personal.care");
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
  });

  it("goes back to the main categories", async () => {
    const { trigger, user } = setup();
    await user.click(trigger);
    await user.click(screen.getByRole("menuitem", { name: "Food and dining" }));
    await user.click(screen.getByRole("menuitem", { name: "Back" }));
    expect(itemNames()).toEqual([
      "Food and dining",
      "Personal care",
      "Transportation",
    ]);
  });

  it("works from the keyboard (opening a group focuses its first subcategory)", async () => {
    const { trigger, user, onChange } = setup();
    trigger.focus();
    await user.keyboard("{ArrowDown}");
    expect(
      screen.getByRole("menuitem", { name: "Food and dining" }),
    ).toHaveFocus();
    await user.keyboard("{Enter}");
    expect(screen.getByRole("menuitem", { name: "Groceries" })).toHaveFocus();
    await user.keyboard("{ArrowDown}{Enter}");
    expect(onChange).toHaveBeenCalledWith("food.coffee");
  });

  it("goes back with the left arrow, to the group it came from", async () => {
    const { trigger, user } = setup();
    trigger.focus();
    await user.keyboard("{ArrowDown}{Enter}{ArrowLeft}");
    expect(itemNames()).toContain("Transportation");
    expect(
      screen.getByRole("menuitem", { name: "Food and dining" }),
    ).toHaveFocus();
  });

  it("closes on Escape without a change and refocuses the trigger", async () => {
    const { trigger, user, onChange } = setup();
    await user.click(trigger);
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
    expect(onChange).not.toHaveBeenCalled();
    expect(trigger).toHaveFocus();
  });

  it("closes on an outside click without a change", async () => {
    const { trigger, user, onChange } = setup();
    await user.click(trigger);
    await user.click(document.body);
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
    expect(onChange).not.toHaveBeenCalled();
  });

  it("shows the placeholder for an unknown value and marks nothing", async () => {
    const { trigger, user } = setup({ value: "nope" });
    expect(trigger).toHaveTextContent("Uncategorized");
    await user.click(trigger);
    for (const item of screen.getAllByRole("menuitem")) {
      expect(item).not.toHaveAttribute("aria-current");
    }
  });

  it("marks the current group and subcategory", async () => {
    const { trigger, user } = setup({ value: "food.coffee" });
    await user.click(trigger);
    expect(
      screen.getByRole("menuitem", { name: "Food and dining" }),
    ).toHaveAttribute("aria-current", "true");
    await user.click(screen.getByRole("menuitem", { name: "Food and dining" }));
    expect(screen.getByRole("menuitem", { name: "Coffee" })).toHaveAttribute(
      "aria-current",
      "true",
    );
  });

  it("doesn't call onChange when the current category is picked again", async () => {
    const { trigger, user, onChange } = setup({ value: "food.coffee" });
    await user.click(trigger);
    await user.click(screen.getByRole("menuitem", { name: "Food and dining" }));
    await user.click(screen.getByRole("menuitem", { name: "Coffee" }));
    expect(onChange).not.toHaveBeenCalled();
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
  });

  it("doesn't open while disabled", async () => {
    const { trigger, user } = setup({ disabled: true });
    await user.click(trigger);
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
  });

  it("closes when the page scrolls", async () => {
    const { trigger, user } = setup();
    await user.click(trigger);
    fireEvent.scroll(window);
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
  });

  it("heightOnlyResizeKeepsTheMenuOpen", async () => {
    // iOS resizes the window when its address bar hides or the keyboard opens.
    const { trigger, user } = setup();
    await user.click(trigger);
    window.innerHeight = window.innerHeight - 80;
    fireEvent(window, new Event("resize"));
    expect(screen.getByRole("menu")).toBeInTheDocument();
  });

  it("widthResizeClosesTheMenu", async () => {
    const { trigger, user } = setup();
    await user.click(trigger);
    const width = window.innerWidth;
    window.innerWidth = width - 200;
    fireEvent(window, new Event("resize"));
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
    window.innerWidth = width;
  });

  it("names the current category to screen readers and voice control", () => {
    const { trigger } = setup({ value: "food.coffee" });
    expect(trigger).toHaveAccessibleName("Category for Kroger, Coffee");
  });

  it("names the placeholder when nothing is chosen", () => {
    const { trigger } = setup();
    expect(trigger).toHaveAccessibleName("Category for Kroger, Uncategorized");
  });

  it("Tab closes the menu and moves on from the trigger, not the end of the page", async () => {
    const { trigger, user, onChange } = setup();
    await user.click(trigger);
    await user.tab();
    expect(screen.queryByRole("menu")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Next field" })).toHaveFocus();
    expect(onChange).not.toHaveBeenCalled();
  });

  it("marks the current group with text, not only color", async () => {
    const { trigger, user } = setup({ value: "food.coffee" });
    await user.click(trigger);
    const group = screen.getByRole("menuitem", { name: /Food and dining/ });
    expect(within(group).getByText("Coffee")).toBeInTheDocument();
    const other = screen.getByRole("menuitem", { name: /Transportation/ });
    expect(within(other).queryByText("Gas")).not.toBeInTheDocument();
  });

  describe("as a phone's bottom sheet", () => {
    afterEach(() => {
      vi.unstubAllGlobals();
    });

    it("aBackdropTapClosesWithoutAChangeAndRefocusesTheTrigger", async () => {
      vi.stubGlobal("matchMedia", (query: string) => ({
        matches: query === "(max-width: 639px)",
        addEventListener: () => {},
        removeEventListener: () => {},
      }));
      const { onChange, trigger, user } = setup();
      await user.click(trigger);

      const backdrop = document.querySelector("[data-sheet-backdrop]");
      expect(backdrop).not.toBeNull();
      await user.click(backdrop as Element);

      expect(screen.queryByRole("menu")).not.toBeInTheDocument();
      expect(onChange).not.toHaveBeenCalled();
      expect(trigger).toHaveFocus();
    });
  });
});
