import {
  QueryClient,
  QueryClientProvider,
  useQuery,
} from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { useState } from "react";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { BulkTagBar } from "@/components/BulkTagBar";
import { TagPicker } from "@/components/TagPicker";
import type { TransactionRow } from "@/lib/categories";
import { meQueryKey } from "@/lib/me";
import { reportDrillQueryKey } from "@/lib/query-keys";

const trip = { id: "g1", name: "Trip", color: "sky" };
const work = { id: "g2", name: "Work", color: "rose" };
const rows: TransactionRow[] = [
  { id: "t1", merchant: "Kroger", merchantKey: "KROGER", tags: [work] },
  { id: "t2", merchant: "Shell", merchantKey: "SHELL", tags: [] },
];

/** The rows as a report's list holds them: cached pages that aren't refetched after an edit. */
function List({ bulk }: { bulk: boolean }) {
  const list = useQuery<{ pages: { items: TransactionRow[] }[] }>({
    queryKey: [...reportDrillQueryKey, "x"],
    enabled: false,
  });
  const [prompted, setPrompted] = useState<string | null>(null);
  const items = list.data?.pages[0].items ?? [];
  return bulk ? (
    <BulkTagBar rows={items} onClear={() => {}} />
  ) : (
    <TagPicker
      row={items[0]}
      prompted={prompted === "t1"}
      onChanged={() => setPrompted("t1")}
      onDismiss={() => setPrompted(null)}
    />
  );
}

function renderList({
  bulk = false,
  role = "member",
  status = 200,
  data = rows,
} = {}) {
  document.cookie = "XSRF-TOKEN=test-token";
  const tags = [trip, work];
  const sent: { url: string; method?: string; body: unknown }[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init?: RequestInit) => {
      if (url === "/api/v1/tags" && init?.method === "GET")
        return Response.json(tags);
      const body = JSON.parse(String(init?.body));
      sent.push({ url, method: init?.method, body });
      if (status !== 200)
        return Response.json({ error: "not_found" }, { status });
      if (url === "/api/v1/tags") {
        const created = { id: "g3", name: body.name, color: "teal" };
        tags.push(created);
        return Response.json(created, { status: 201 });
      }
      if (url === "/api/v1/transactions/tags")
        return new Response(null, { status: 204 });
      return Response.json({
        ...rows[0],
        tags: tags.filter((tag) => body.tagIds.includes(tag.id)),
      });
    }),
  );
  const client = new QueryClient();
  client.setQueryData(meQueryKey, { id: "u1", role });
  client.setQueryData([...reportDrillQueryKey, "x"], {
    pages: [{ items: data }],
    pageParams: [undefined],
  });
  render(
    <MemoryRouter>
      <QueryClientProvider client={client}>
        <List bulk={bulk} />
      </QueryClientProvider>
    </MemoryRouter>,
  );
  return sent;
}

afterEach(() => vi.unstubAllGlobals());

const open = (name: string) =>
  userEvent.click(screen.getByRole("button", { name }));

describe("TagPicker", () => {
  it("guestsOnlySeeTheChips", () => {
    renderList({ role: "guest" });
    expect(screen.getByRole("link", { name: "Open tag Work" })).toBeVisible();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("tickingSavesTheWholeSetThenOffersTheRule", async () => {
    const sent = renderList();
    await open("Edit tags on Kroger");
    expect(await screen.findByRole("checkbox", { name: "Work" })).toBeChecked();
    await userEvent.click(screen.getByRole("checkbox", { name: "Trip" }));

    // The rule gets every tag on the row, so the offer names both.
    expect(
      await screen.findByText("Always add Work and Trip for “Kroger”?"),
    ).toBeInTheDocument();
    expect(sent).toEqual([
      {
        url: "/api/v1/transactions/t1/tags",
        method: "PUT",
        body: { tagIds: ["g2", "g1"], alwaysForMerchant: false },
      },
    ]);
    expect(screen.getByRole("link", { name: "Open tag Trip" })).toBeVisible();

    await open("Always do this");
    expect(
      await screen.findByText(/^Done: every “Kroger” now gets/),
    ).toBeInTheDocument();
    expect(sent.at(-1)?.body).toEqual({
      tagIds: ["g2", "g1"],
      alwaysForMerchant: true,
    });
  });

  it("takingATagOffOffersNothing", async () => {
    const sent = renderList();
    await open("Edit tags on Kroger");
    await userEvent.click(
      await screen.findByRole("checkbox", { name: "Work" }),
    );

    await waitFor(() =>
      expect(screen.queryByRole("link")).not.toBeInTheDocument(),
    );
    expect(sent[0].body).toEqual({ tagIds: [], alwaysForMerchant: false });
    expect(screen.queryByText(/^Always add/)).not.toBeInTheDocument();
  });

  it("quickTicksEachBuildOnTheLast", async () => {
    const sent = renderList();
    await open("Edit tags on Kroger");
    const box = await screen.findByRole("checkbox", { name: "Trip" });
    box.click();
    screen.getByRole("checkbox", { name: "Work" }).click();

    await waitFor(() => expect(sent).toHaveLength(2));
    expect(sent.at(-1)?.body).toMatchObject({ tagIds: ["g1"] });
  });

  it("enterCreatesAndAddsTheTag", async () => {
    const sent = renderList();
    await open("Edit tags on Kroger");
    await screen.findByRole("checkbox", { name: "Trip" });
    await userEvent.keyboard("Taxes{Enter}");

    expect(
      await screen.findByRole("link", { name: "Open tag Taxes" }),
    ).toBeInTheDocument();
    expect(sent.map((s) => s.body)).toEqual([
      { name: "Taxes" },
      { tagIds: ["g2", "g3"], alwaysForMerchant: false },
    ]);
  });

  it("enterOnAnExistingNameAddsItInsteadOfASecondOne", async () => {
    const sent = renderList();
    await open("Edit tags on Kroger");
    await screen.findByRole("checkbox", { name: "Trip" });
    await userEvent.keyboard("trip{Enter}");

    await waitFor(() =>
      expect(sent.map((s) => s.body)).toEqual([
        { tagIds: ["g2", "g1"], alwaysForMerchant: false },
      ]),
    );
  });

  it("escapeClosesItAndReturnsFocus", async () => {
    renderList();
    await open("Edit tags on Kroger");
    await userEvent.keyboard("{Escape}");
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Edit tags on Kroger" }),
    ).toHaveFocus();
  });

  it("aRefusedChangePutsTheTagsBack", async () => {
    renderList({ status: 404 });
    await open("Edit tags on Kroger");
    await userEvent.click(
      await screen.findByRole("checkbox", { name: "Trip" }),
    );

    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(
      screen.queryByRole("link", { name: "Open tag Trip" }),
    ).not.toBeInTheDocument();
  });
});

describe("BulkTagBar", () => {
  it("isHiddenForGuestsAndWithNothingSelected", () => {
    renderList({ bulk: true, role: "guest" });
    renderList({ bulk: true, data: [] });
    expect(screen.queryByText(/selected/)).not.toBeInTheDocument();
  });

  it("addsATagToEverySelectedRow", async () => {
    const sent = renderList({ bulk: true });
    expect(screen.getByText("2 selected")).toBeInTheDocument();
    await open("Add tag");
    await userEvent.click(
      await within(screen.getByRole("dialog")).findByRole("button", {
        name: "Trip",
      }),
    );

    expect(
      await screen.findByText("Added Trip to 2 transactions."),
    ).toBeInTheDocument();
    expect(sent).toEqual([
      {
        url: "/api/v1/transactions/tags",
        method: "POST",
        body: {
          transactionIds: ["t1", "t2"],
          addTagIds: ["g1"],
          removeTagIds: [],
        },
      },
    ]);
  });

  it("removeOffersOnlyTagsTheRowsHave", async () => {
    const sent = renderList({ bulk: true });
    await open("Remove tag");
    const panel = within(screen.getByRole("dialog"));
    expect(
      panel.queryByRole("button", { name: "Trip" }),
    ).not.toBeInTheDocument();
    await userEvent.click(panel.getByRole("button", { name: "Work" }));

    await screen.findByText("Removed Work from 2 transactions.");
    expect(sent[0].body).toMatchObject({ addTagIds: [], removeTagIds: ["g2"] });
    // The cached rows lost it, so there's nothing left to remove.
    expect(screen.getByRole("button", { name: "Remove tag" })).toBeDisabled();
  });
});
