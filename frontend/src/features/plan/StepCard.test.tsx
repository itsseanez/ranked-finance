import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { StepCard } from "@/features/plan/StepCard";
import type { PlanStep } from "@/lib/plan";

describe("StepCard", () => {
  it("isALinkTargetByItsNumber", () => {
    // Home's "Step 1 of your plan" links to /plan#step-1.
    const step = {
      id: "s1",
      number: 1,
      status: "now",
      kind: "cushion",
    } as PlanStep;
    render(
      <QueryClientProvider client={new QueryClient()}>
        <MemoryRouter>
          <ol>
            <StepCard step={step} context={{ currency: "USD", ladder: [] }} />
          </ol>
        </MemoryRouter>
      </QueryClientProvider>,
    );
    const card = screen.getByRole("listitem");
    expect(card).toHaveAttribute("id", "step-1");
    expect(card).toHaveAttribute("tabindex", "-1");
  });
});
