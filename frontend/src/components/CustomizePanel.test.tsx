import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useRef, useState } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CustomizeButton, CustomizePanel } from "@/components/CustomizePanel";
import type { CardState } from "@/lib/card-layouts";

const names = { a: "Alpha", b: "Beta", c: "Gamma" };
const start: CardState[] = [
  { key: "a", hidden: false },
  { key: "b", hidden: false },
  { key: "c", hidden: true },
];

/** Answers the 900px query: true is the wide side panel, false the phone sheet. */
const screenIs = (wide: boolean) =>
  vi.stubGlobal("matchMedia", (query: string) => ({
    matches: wide && query.includes("900px"),
    addEventListener: () => {},
    removeEventListener: () => {},
  }));

const onReset = vi.fn();
const onRetry = vi.fn();

function Page({ saveFailed = false }: { saveFailed?: boolean }) {
  const [open, setOpen] = useState(false);
  const [cards, setCards] = useState(start);
  const button = useRef<HTMLButtonElement>(null);
  return (
    <>
      <CustomizeButton ref={button} onClick={() => setOpen(true)} />
      <input aria-label="On the page" />
      {open && (
        <CustomizePanel
          pageName="Home"
          cards={cards}
          names={names}
          onChange={setCards}
          onReset={onReset}
          onClose={() => setOpen(false)}
          returnFocus={button}
          saveFailed={saveFailed}
          onRetry={onRetry}
        />
      )}
    </>
  );
}

const button = (name: string) => screen.getByRole("button", { name });
const rows = () =>
  within(screen.getByRole("list", { name: "Cards" }))
    .getAllByRole("listitem")
    .map((row) => row.textContent);
const press = async (name: string) => {
  button(name).focus();
  await userEvent.keyboard("{Enter}");
};

afterEach(() => {
  vi.unstubAllGlobals();
  vi.clearAllMocks();
});

describe.each([
  ["wide", true],
  ["phone", false],
])("CustomizePanel (%s)", (_, wide) => {
  const open = async (props = {}) => {
    screenIs(wide);
    render(<Page {...props} />);
    await userEvent.click(button("Customize"));
    return screen.getByRole("dialog", { name: "Customize Home" });
  };

  it("focusMovesInAndOnlyThePhoneSheetIsModal", async () => {
    const panel = await open();

    expect(panel).toContainElement(document.activeElement as HTMLElement);
    if (wide) expect(panel).not.toHaveAttribute("aria-modal", "true");
    else expect(panel).toHaveAttribute("aria-modal", "true");
  });

  it("focusFollowsTheRowAndMovesAreAnnounced", async () => {
    await open();
    const live = screen.getByTestId("customize-live");
    expect(live).toHaveAttribute("aria-live", "polite");
    expect(button("Move Alpha up")).toBeDisabled();
    expect(button("Move Gamma down")).toBeDisabled();

    await press("Move Alpha down");
    expect(rows()).toEqual(["Beta", "Alpha", "Gamma"]);
    expect(button("Move Alpha down")).toHaveFocus();
    expect(live).toHaveTextContent("Alpha moved to position 2 of 3");

    // On the last row Move down is disabled, so focus goes to Move up.
    await userEvent.keyboard("{Enter}");
    expect(rows()).toEqual(["Beta", "Gamma", "Alpha"]);
    expect(button("Move Alpha down")).toBeDisabled();
    expect(button("Move Alpha up")).toHaveFocus();
    expect(live).toHaveTextContent("Alpha moved to position 3 of 3");

    // And the same at the top.
    await userEvent.keyboard("{Enter}");
    expect(button("Move Alpha up")).toHaveFocus();
    await userEvent.keyboard("{Enter}");
    expect(rows()).toEqual(["Alpha", "Beta", "Gamma"]);
    expect(button("Move Alpha down")).toHaveFocus();
  });

  it("theSwitchShowsAndHidesACard", async () => {
    await open();
    const live = screen.getByTestId("customize-live");
    const alpha = screen.getByRole("switch", { name: "Show Alpha" });
    expect(alpha).toHaveAttribute("aria-checked", "true");

    await userEvent.click(alpha);
    expect(alpha).toHaveAttribute("aria-checked", "false");
    expect(live).toHaveTextContent("Alpha hidden");

    await userEvent.click(screen.getByRole("switch", { name: "Show Gamma" }));
    expect(live).toHaveTextContent("Gamma shown");
  });

  it("escapeAndDoneCloseAndReturnFocus", async () => {
    await open();
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(button("Customize")).toHaveFocus();

    await userEvent.click(button("Customize"));
    await userEvent.click(button("Done"));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(button("Customize")).toHaveFocus();
  });

  it("resetIsAnnounced", async () => {
    await open();
    await userEvent.click(button("Reset layout"));

    expect(onReset).toHaveBeenCalledOnce();
    expect(screen.getByTestId("customize-live")).toHaveTextContent(
      "Layout reset to default",
    );
  });

  it("aFailedSaveOffersRetry", async () => {
    const panel = await open({ saveFailed: true });
    expect(panel).toHaveTextContent("Your layout couldn't be saved.");
    await userEvent.click(button("Retry"));
    expect(onRetry).toHaveBeenCalledOnce();
  });
});

describe.each([
  ["wide", true],
  ["phone", false],
])("CustomizePanel opened from an empty page (%s)", (_, wide) => {
  it("focusGoesToThePagesCustomizeWhenItsOpenerIsGone", async () => {
    screenIs(wide);
    function EmptyPage() {
      const [open, setOpen] = useState(false);
      const [cards, setCards] = useState([{ key: "a", hidden: true }]);
      const main = useRef<HTMLButtonElement>(null);
      return (
        <>
          <CustomizeButton ref={main} onClick={() => setOpen(true)} />
          {cards[0].hidden && (
            <button type="button" onClick={() => setOpen(true)}>
              Empty
            </button>
          )}
          {open && (
            <CustomizePanel
              pageName="Home"
              cards={cards}
              names={names}
              onChange={setCards}
              onReset={onReset}
              onClose={() => setOpen(false)}
              returnFocus={main}
            />
          )}
        </>
      );
    }
    render(<EmptyPage />);
    await userEvent.click(button("Empty"));
    await userEvent.click(screen.getByRole("switch", { name: "Show Alpha" }));
    await userEvent.keyboard("{Escape}");
    expect(button("Customize")).toHaveFocus();
  });
});

describe("CustomizePanel beside the page", () => {
  it("escapeInThePageBehindLeavesThePanelOpen", async () => {
    screenIs(true);
    render(<Page />);
    await userEvent.click(button("Customize"));
    await userEvent.click(screen.getByRole("textbox", { name: "On the page" }));
    await userEvent.keyboard("{Escape}");
    expect(screen.getByRole("dialog")).toBeInTheDocument();
  });
});
