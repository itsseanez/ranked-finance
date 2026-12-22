import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { describe, expect, it, vi } from "vitest";
import { Modal } from "@/components/Modal";

function Stacked({ onCloseBottom }: { onCloseBottom: () => void }) {
  const [top, setTop] = useState(true);
  return (
    <>
      <Modal title="Bottom" onClose={onCloseBottom}>
        <button type="button">Bottom one</button>
        <button type="button">Bottom two</button>
      </Modal>
      {top && (
        <Modal title="Top" onClose={() => setTop(false)}>
          <input aria-label="Top one" />
          <input aria-label="Top two" />
        </Modal>
      )}
    </>
  );
}

function Swapping({ focusTitleOnChange }: { focusTitleOnChange?: boolean }) {
  const [step, setStep] = useState(1);
  return (
    <Modal
      title={`Step ${step}`}
      onClose={() => {}}
      focusTitleOnChange={focusTitleOnChange}
    >
      <button type="button" onClick={() => setStep(2)}>
        Next
      </button>
      <button type="button">Last</button>
    </Modal>
  );
}

describe("Modal", () => {
  it("shiftTabFromTheHeadingStaysInTheModal", async () => {
    const user = userEvent.setup();
    render(<Swapping focusTitleOnChange />);

    await user.click(screen.getByRole("button", { name: "Next" }));
    expect(screen.getByRole("heading", { name: "Step 2" })).toHaveFocus();
    await user.tab({ shift: true });

    expect(screen.getByRole("button", { name: "Last" })).toHaveFocus();
  });

  it("titleChangeKeepsFocusUnlessAskedToMoveIt", async () => {
    const user = userEvent.setup();
    render(<Swapping />);

    await user.click(screen.getByRole("button", { name: "Next" }));

    expect(screen.getByRole("heading", { name: "Step 2" })).not.toHaveFocus();
  });

  it("onlyTheTopModalHandlesTabAndEscape", async () => {
    const user = userEvent.setup();
    const onCloseBottom = vi.fn();
    render(<Stacked onCloseBottom={onCloseBottom} />);

    expect(screen.getByRole("textbox", { name: "Top one" })).toHaveFocus();
    await user.tab();
    expect(screen.getByRole("textbox", { name: "Top two" })).toHaveFocus();
    await user.tab();
    expect(
      within(screen.getByRole("dialog", { name: "Top" })).getByRole("button", {
        name: "Close",
      }),
    ).toHaveFocus();
    await user.tab();
    expect(screen.getByRole("textbox", { name: "Top one" })).toHaveFocus();

    await user.keyboard("{Escape}");
    expect(screen.queryByRole("dialog", { name: "Top" })).toBeNull();
    expect(onCloseBottom).not.toHaveBeenCalled();

    // The bottom one is on top now: it gets the keys.
    await user.keyboard("{Escape}");
    expect(onCloseBottom).toHaveBeenCalledTimes(1);
  });

  it("aSingleModalTrapsTabAndClosesOnEscape", async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(
      <>
        <button type="button">Opener</button>
        <Modal title="Only" onClose={onClose}>
          <button type="button">One</button>
          <button type="button">Two</button>
        </Modal>
      </>,
    );
    expect(screen.getByRole("button", { name: "One" })).toHaveFocus();
    await user.tab();
    await user.tab();
    expect(screen.getByRole("button", { name: "Close" })).toHaveFocus();
    await user.tab();
    expect(screen.getByRole("button", { name: "One" })).toHaveFocus();
    await user.keyboard("{Escape}");
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("aBackArrowIsInTheTabLoopButNotTheFirstFocus", async () => {
    const user = userEvent.setup();
    const onBack = vi.fn();
    render(
      <Modal
        title="With back"
        onClose={() => {}}
        back={{ label: "Back", onClick: onBack }}
      >
        <button type="button">One</button>
        <button type="button">Two</button>
      </Modal>,
    );
    expect(screen.getByRole("button", { name: "One" })).toHaveFocus();

    screen.getByRole("heading", { name: "With back" }).focus();
    await user.tab({ shift: true });
    expect(screen.getByRole("button", { name: "Back" })).toHaveFocus();
    await user.tab({ shift: true });
    expect(screen.getByRole("button", { name: "Two" })).toHaveFocus();
    await user.tab();
    expect(screen.getByRole("button", { name: "Back" })).toHaveFocus();

    await user.keyboard("{Enter}");
    expect(onBack).toHaveBeenCalledTimes(1);
  });

  it("theXClosesAndStaysInTheTabLoop", async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();
    render(
      <Modal title="With X" onClose={onClose}>
        <button type="button">One</button>
      </Modal>,
    );
    expect(screen.getByRole("button", { name: "One" })).toHaveFocus();
    await user.tab();
    expect(screen.getByRole("button", { name: "Close" })).toHaveFocus();
    await user.tab();
    expect(screen.getByRole("button", { name: "One" })).toHaveFocus();

    await user.click(screen.getByRole("button", { name: "Close" }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("theHintRowShowsTheKeysItIsGiven", () => {
    const hints = () =>
      screen
        .getAllByRole("listitem")
        .filter((li) => li.querySelector("kbd"))
        .map((li) => li.textContent);
    const { unmount } = render(
      <Modal title="List" onClose={() => {}} hints="list">
        <button type="button">One</button>
      </Modal>,
    );
    expect(hints()).toEqual([
      "↑ ↓ to navigate",
      "Enter to select",
      "Esc to close",
    ]);
    unmount();

    const form = render(
      <Modal title="Form" onClose={() => {}} hints={{ enter: "to save" }}>
        <button type="button">One</button>
      </Modal>,
    );
    expect(hints()).toEqual(["Enter to save", "Esc to close"]);
    form.unmount();

    render(
      <Modal title="Plain" onClose={() => {}}>
        <button type="button">One</button>
      </Modal>,
    );
    expect(hints()).toEqual(["Esc to close"]);
  });

  it("shiftTabFromTheHeadingWithoutABackArrowWrapsToTheLastItem", async () => {
    const user = userEvent.setup();
    render(
      <Modal title="No back" onClose={() => {}}>
        <button type="button">One</button>
        <button type="button">Two</button>
      </Modal>,
    );
    screen.getByRole("heading", { name: "No back" }).focus();

    await user.tab({ shift: true });

    expect(screen.getByRole("button", { name: "Two" })).toHaveFocus();
  });

  it("focusStartsOnTheControlMarkedDataAutofocus", () => {
    render(
      <Modal title="Confirm" onClose={() => {}}>
        <input aria-label="Field" />
        <button type="button" data-autofocus>
          Confirm
        </button>
      </Modal>,
    );
    expect(screen.getByRole("button", { name: "Confirm" })).toHaveFocus();
  });
});
