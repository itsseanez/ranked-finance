import { fireEvent, render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { Avatar } from "@/components/Avatar";

describe("Avatar", () => {
  it("showsOneInitialForAOneWordName", () => {
    const { container } = render(<Avatar name="Sam" />);
    expect(container.textContent).toBe("S");
  });

  it("fallsBackToInitialsWhenThePhotoFails", () => {
    const { container } = render(
      <Avatar name="Alex Rivera" photoUrl="/api/v1/people/p2/photo?v=1" />,
    );
    fireEvent.error(container.querySelector("img")!);
    expect(container.querySelector("img")).toBeNull();
    expect(container.textContent).toBe("AR");
  });
});
