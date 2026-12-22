import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { Sparkline } from "@/components/Sparkline";

describe("Sparkline", () => {
  it("aNullPercentShowsTheLineAlone", () => {
    const { container } = render(
      <Sparkline points={["1.00", "2.00"]} percent={null} debt={false} />,
    );
    expect(container.querySelector("svg")).not.toBeNull();
    expect(container.textContent).toBe("");
  });

  it("debtColorsSwap", () => {
    const { rerender, getByText } = render(
      <Sparkline points={["1.00", "2.00"]} percent="5.0" debt={false} />,
    );
    expect(getByText("5.0%")).toHaveClass("text-gain");
    rerender(<Sparkline points={["1.00", "2.00"]} percent="5.0" debt />);
    expect(getByText("5.0%")).toHaveClass("text-debt");
  });

  it("aFlatSeriesDrawsAMiddleLine", () => {
    const { container } = render(
      <Sparkline points={["3.00", "3.00"]} percent="0.0" debt={false} />,
    );
    const points = container.querySelector("polyline")?.getAttribute("points");
    expect(points).toBe("1,10 31,10");
  });

  it("underTwoPointsDrawsNothing", () => {
    const { container } = render(
      <Sparkline points={["1.00"]} percent={null} debt={false} />,
    );
    expect(container).toBeEmptyDOMElement();
  });

  it("zeroIsMuted", () => {
    const { getByText } = render(
      <Sparkline points={["1.00", "1.00"]} percent="0.0" debt={false} />,
    );
    expect(getByText("0.0%")).toHaveClass("text-ink/70");
  });
});
