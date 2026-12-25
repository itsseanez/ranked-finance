import { fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ColorWheel } from "@/components/ColorWheel";

describe("ColorWheel", () => {
  it("theKeyboardTurnsTheHue", async () => {
    const onChange = vi.fn();
    render(<ColorWheel value="#ff0000" onChange={onChange} />);
    screen.getByRole("slider", { name: "Color wheel" }).focus();
    await userEvent.keyboard("{ArrowRight}{ArrowRight}");
    expect(onChange).toHaveBeenLastCalledWith("#ff2a00");
  });

  it("aTypedCodeCountsOnlyOnceItsAColor", () => {
    const onChange = vi.fn();
    render(<ColorWheel value="#ff0000" onChange={onChange} />);
    const code = screen.getByRole("textbox", { name: "Color code" });
    fireEvent.change(code, { target: { value: "#00f0" } });
    expect(onChange).not.toHaveBeenCalled();
    fireEvent.change(code, { target: { value: "#0E7490" } });
    expect(onChange).toHaveBeenCalledWith("#0e7490");
  });

  it("theHueSurvivesGoingThroughBlack", () => {
    const onChange = vi.fn();
    render(<ColorWheel value="#0000ff" onChange={onChange} />);
    const brightness = screen.getByRole("slider", { name: "Brightness" });
    fireEvent.change(brightness, { target: { value: "0" } });
    expect(onChange).toHaveBeenLastCalledWith("#000000");
    fireEvent.change(brightness, { target: { value: "100" } });
    expect(onChange).toHaveBeenLastCalledWith("#0000ff");
  });
});
