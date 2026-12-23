import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { renderHook } from "@testing-library/react";
import type { ReactNode } from "react";
import { describe, expect, it } from "vitest";
import { canEditAs, useCanEdit } from "@/lib/can-edit";
import { meQueryKey, type Me } from "@/lib/me";

function renderAs(me: Me | undefined) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, enabled: false } },
  });
  if (me) client.setQueryData(meQueryKey, me);
  const wrapper = ({ children }: { children: ReactNode }) => (
    <QueryClientProvider client={client}>{children}</QueryClientProvider>
  );
  return renderHook(() => useCanEdit(), { wrapper }).result.current;
}

describe("useCanEdit", () => {
  it("guestsCannotEdit", () => {
    expect(renderAs({ role: "guest" })).toBe(false);
    expect(canEditAs("guest")).toBe(false);
  });

  it("membersCanEdit", () => {
    expect(renderAs({ role: "member" })).toBe(true);
    expect(renderAs({ role: "admin" })).toBe(true);
  });

  it("nobodyEditsUntilTheRoleIsKnown", () => {
    expect(renderAs(undefined)).toBe(false);
    expect(renderAs({})).toBe(false);
  });
});
