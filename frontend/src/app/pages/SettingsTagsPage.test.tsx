import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { SettingsTagsPage } from "@/app/pages/SettingsTagsPage";

type Stored = {
  id: string;
  name: string;
  color: string;
  transactionCount: number;
};

function renderPage(role = "member") {
  let tags: Stored[] = [
    { id: "g1", name: "Trip", color: "sky", transactionCount: 1200 },
    { id: "g2", name: "Work", color: "slate", transactionCount: 1 },
  ];
  const sent: { url: string; method: string; body: unknown }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      if (url === "/api/v1/me") return Response.json({ id: "u1", role });
      if (method === "GET")
        return Response.json(url === "/api/v1/tags" ? tags : []);
      const body = init?.body ? JSON.parse(String(init.body)) : undefined;
      sent.push({ url, method, body });
      if (method === "DELETE") {
        tags = tags.filter((tag) => !url.endsWith(tag.id));
        return new Response(null, { status: 204 });
      }
      if (tags.some((t) => t.name.toLowerCase() === body.name?.toLowerCase()))
        return Response.json(
          {
            status: 409,
            error: "conflict",
            detail: "This household already has a tag called 'Trip'.",
          },
          {
            status: 409,
            headers: { "Content-Type": "application/problem+json" },
          },
        );
      return Response.json({ id: "g3", ...body });
    }),
  );
  render(
    <MemoryRouter>
      <QueryClientProvider client={new QueryClient()}>
        <SettingsTagsPage />
      </QueryClientProvider>
    </MemoryRouter>,
  );
  return sent;
}

beforeEach(() => {
  document.cookie = "XSRF-TOKEN=test-token";
});
afterEach(() => vi.unstubAllGlobals());

const choose = async (tag: string, action: string) => {
  await userEvent.click(
    await screen.findByRole("button", { name: `Actions for ${tag}` }),
  );
  await userEvent.click(screen.getByRole("menuitem", { name: action }));
  return within(await screen.findByRole("dialog"));
};

describe("SettingsTagsPage", () => {
  it("listsTagsWithCountsAndLinks", async () => {
    renderPage();
    expect(await screen.findByRole("link", { name: "Trip" })).toHaveAttribute(
      "href",
      "/reports/tags/g1",
    );
    expect(screen.getByText("1,200 transactions")).toBeInTheDocument();
    expect(screen.getByText("1 transaction")).toBeInTheDocument();
  });

  it("guestsOnlyLook", async () => {
    renderPage("guest");
    await screen.findByRole("link", { name: "Trip" });
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("createsWithTheLeastUsedColor", async () => {
    const sent = renderPage();
    await userEvent.click(
      await screen.findByRole("button", { name: "New tag" }),
    );
    const dialog = within(await screen.findByRole("dialog"));
    expect(dialog.getByRole("radio", { name: "Gold" })).toBeChecked();
    await userEvent.click(dialog.getByRole("button", { name: "Create tag" }));
    expect(dialog.getByText("Enter a name.")).toBeInTheDocument();
    await userEvent.type(dialog.getByLabelText("Name"), " Taxes {Enter}");

    await vi.waitFor(() =>
      expect(sent).toEqual([
        {
          url: "/api/v1/tags",
          method: "POST",
          body: { name: "Taxes", color: "gold" },
        },
      ]),
    );
    await vi.waitFor(() =>
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
    );
  });

  it("aNameAlreadyTakenIsExplainedByTheField", async () => {
    renderPage();
    const dialog = await choose("Work", "Edit");
    await userEvent.clear(dialog.getByLabelText("Name"));
    await userEvent.type(dialog.getByLabelText("Name"), "trip{Enter}");
    expect(await dialog.findByText(/already has a tag/)).toBeInTheDocument();
    expect(dialog.getByLabelText("Name")).toBeInvalid();
  });

  it("deleteSaysHowManyLoseItWithTheButtonFocused", async () => {
    const sent = renderPage();
    const dialog = await choose("Trip", "Delete");
    expect(
      dialog.getByText(/^1,200 transactions will lose this tag/),
    ).toBeInTheDocument();
    expect(dialog.getByRole("button", { name: "Delete" })).toHaveFocus();
    expect(
      dialog.queryByRole("button", { name: "Cancel" }),
    ).not.toBeInTheDocument();
    await userEvent.keyboard("{Enter}");

    await vi.waitFor(() =>
      expect(
        screen.queryByRole("link", { name: "Trip" }),
      ).not.toBeInTheDocument(),
    );
    expect(sent[0]).toMatchObject({ url: "/api/v1/tags/g1", method: "DELETE" });
  });

  it("mergeSendsTheChosenTarget", async () => {
    const sent = renderPage();
    const dialog = await choose("Work", "Merge into another tag");
    expect(dialog.getByRole("button", { name: "Merge" })).toBeDisabled();
    await userEvent.selectOptions(dialog.getByLabelText("Merge into"), "Trip");
    await userEvent.click(dialog.getByRole("button", { name: "Merge" }));

    await vi.waitFor(() =>
      expect(sent).toEqual([
        {
          url: "/api/v1/tags/g2/merge",
          method: "POST",
          body: { targetTagId: "g1" },
        },
      ]),
    );
  });
});
