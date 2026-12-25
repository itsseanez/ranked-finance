import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ProfileSettingsPage } from "@/features/households/ProfileSettingsPage";
import { shrinkPhoto } from "@/features/households/shrink-photo";
import { text } from "@/features/households/text";

// jsdom has no canvas: the shrinking itself is tested in shrink-photo.test.ts.
vi.mock("@/features/households/shrink-photo", async (importOriginal) => ({
  ...(await importOriginal<
    typeof import("@/features/households/shrink-photo")
  >()),
  shrinkPhoto: vi.fn(),
}));

const t = text.profile;
/** The upload button's name: "Upload photo" with "(optional)" beside it. */
const uploadPhoto = `${t.addPhoto} ${t.optional}`;

type Call = { path: string; method: string; body: unknown };

type MeState = {
  displayName: string;
  hasPhoto: boolean;
  photoVersion?: string;
};

const meBody = (me: MeState) => ({
  id: "p1",
  displayName: me.displayName,
  email: "sam@example.com",
  household: { id: "a", name: "Rivera household" },
  role: "member",
  households: [{ id: "a", name: "Rivera household", role: "member" }],
  hasPhoto: me.hasPhoto,
  photoVersion: me.photoVersion,
});

/** A tiny server: `me` changes with each write, like the real one. */
function stubFetch(initial: MeState) {
  document.cookie = "XSRF-TOKEN=test-token";
  const me = { ...initial };
  let about: Record<string, unknown> = {};
  const calls: Call[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: string, init: RequestInit = {}) => {
      const method = (init.method ?? "GET").toUpperCase();
      const body =
        typeof init.body === "string" ? JSON.parse(init.body) : init.body;
      calls.push({ path: input, method, body });
      if (input === "/api/v1/me" && method === "GET")
        return Response.json(meBody(me));
      if (input === "/api/v1/me" && method === "PATCH") {
        me.displayName = (body as { displayName: string }).displayName;
        return Response.json(meBody(me));
      }
      if (input === "/api/v1/me/photo" && method === "PUT") {
        me.hasPhoto = true;
        me.photoVersion = "2";
        return new Response(null, { status: 204 });
      }
      if (input === "/api/v1/me/about" && method === "GET")
        return Response.json(about);
      if (input === "/api/v1/me/about" && method === "PUT") {
        about = body as typeof about;
        return Response.json(about);
      }
      if (input === "/api/v1/peers" && method === "GET")
        return Response.json({
          usOnly: false,
          referenceName: "Alex",
          requested: {
            ageBand: "35_44",
            householdType: "couple",
            unit: "household",
          },
        });
      if (input === "/api/v1/me/photo" && method === "DELETE") {
        me.hasPhoto = false;
        me.photoVersion = undefined;
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch: ${method} ${input}`);
    }),
  );
  return calls;
}

function renderPage(entry = "/") {
  const router = createMemoryRouter(
    [{ path: "/", element: <ProfileSettingsPage /> }],
    { initialEntries: [entry] },
  );
  return render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
}

afterEach(() => {
  vi.unstubAllGlobals();
  vi.mocked(shrinkPhoto).mockReset();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

/** The Personal card's Save (About you has its own). */
function saveNameButton() {
  return within(
    screen.getByRole("region", { name: t.personalHeading }),
  ).getByRole("button", { name: t.save });
}

describe("ProfileSettingsPage", () => {
  // The server picks the reference person and the couple rule, so the line shows its answer.
  it("groupLineShowsTheHouseholdsGroup", async () => {
    stubFetch({ displayName: "Sam", hasPhoto: false });
    renderPage();

    expect(
      await screen.findByText(
        "Your household is compared with: Couples, 35–44 (based on Alex)",
      ),
    ).toBeInTheDocument();
  });

  it("profileRenamesYou", async () => {
    const calls = stubFetch({ displayName: "Sam", hasPhoto: false });
    renderPage();

    const name = await screen.findByLabelText(t.nameLabel);
    await waitFor(() => expect(name).toHaveValue("Sam"));
    await userEvent.clear(name);
    await userEvent.type(name, "  Sam Rivera  ");
    await userEvent.click(saveNameButton());

    expect(await screen.findByText(t.saved)).toBeInTheDocument();
    const patch = calls.find((c) => c.method === "PATCH");
    expect(patch).toEqual({
      path: "/api/v1/me",
      method: "PATCH",
      body: { displayName: "Sam Rivera" },
    });
    expect(screen.getByLabelText(t.nameLabel)).toHaveValue("Sam Rivera");
  });

  it("profileRefusesABlankName", async () => {
    const calls = stubFetch({ displayName: "Sam", hasPhoto: false });
    renderPage();

    const name = await screen.findByLabelText(t.nameLabel);
    await waitFor(() => expect(name).toHaveValue("Sam"));
    await userEvent.clear(name);
    await userEvent.type(name, "   ");
    await userEvent.click(saveNameButton());

    expect(await screen.findByText(t.nameRequired)).toBeInTheDocument();
    expect(calls.some((c) => c.method === "PATCH")).toBe(false);
  });

  it("profilePhotoIsShrunkBeforeUpload", async () => {
    const calls = stubFetch({ displayName: "Sam Rivera", hasPhoto: false });
    // What shrinkPhoto makes: a 256×256 WebP, far under the server's 512 KB.
    const shrunk = new Blob([new Uint8Array(18_000)], { type: "image/webp" });
    vi.mocked(shrinkPhoto).mockResolvedValue(shrunk);
    const { container } = renderPage();
    const photo = new File([new Uint8Array(3_000_000)], "IMG_0001.jpg", {
      type: "image/jpeg",
    });

    await screen.findByRole("button", { name: uploadPhoto });
    await userEvent.upload(screen.getByLabelText(t.choosePhoto), photo);

    await waitFor(() =>
      expect(calls.some((c) => c.method === "PUT")).toBe(true),
    );
    expect(shrinkPhoto).toHaveBeenCalledWith(photo);
    const put = calls.find((c) => c.method === "PUT")!;
    expect(put.path).toBe("/api/v1/me/photo");
    expect(put.body).toBe(shrunk);
    expect((put.body as Blob).size).toBeLessThanOrEqual(512 * 1024);
    // The new photo shows, and the buttons now change or remove it.
    const change = await screen.findByRole("button", { name: t.changePhoto });
    // Said aloud, and focus stays on the button that started it.
    await waitFor(() =>
      expect(screen.getByRole("status")).toHaveTextContent(t.photoUpdated),
    );
    await waitFor(() => expect(change).toHaveFocus());
    expect(container.querySelector("img")).toHaveAttribute(
      "src",
      "/api/v1/people/p1/photo?v=2",
    );
  });

  it("profilePhotoSaysSoWhenTheFileIsntAnImage", async () => {
    const calls = stubFetch({ displayName: "Sam", hasPhoto: false });
    const { NotAnImageError } =
      await import("@/features/households/shrink-photo");
    vi.mocked(shrinkPhoto).mockRejectedValue(new NotAnImageError());
    renderPage();

    await screen.findByRole("button", { name: uploadPhoto });
    await userEvent.upload(
      screen.getByLabelText(t.choosePhoto),
      new File(["junk"], "fake.jpg", { type: "image/jpeg" }),
    );

    expect(await screen.findByRole("alert")).toHaveTextContent(t.notAnImage);
    expect(calls.some((c) => c.method === "PUT")).toBe(false);
  });

  it("profilePhotoUploadFailureSaysCheckYourConnection", async () => {
    stubFetch({ displayName: "Sam", hasPhoto: false });
    vi.mocked(shrinkPhoto).mockResolvedValue(
      new Blob([new Uint8Array(10)], { type: "image/webp" }),
    );
    const realFetch = globalThis.fetch;
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: string, init: RequestInit = {}) => {
        if (input === "/api/v1/me/photo")
          throw new TypeError("Failed to fetch");
        return realFetch(input, init);
      }),
    );
    renderPage();

    await screen.findByRole("button", { name: uploadPhoto });
    await userEvent.upload(
      screen.getByLabelText(t.choosePhoto),
      new File(["x"], "big.jpg", { type: "image/jpeg" }),
    );

    expect(await screen.findByRole("alert")).toHaveTextContent(t.uploadFailed);
  });

  it("profilePhotoSaysSoWhenTheBrowserCantOpenIt", async () => {
    stubFetch({ displayName: "Sam", hasPhoto: false });
    const { UnreadablePhotoError } =
      await import("@/features/households/shrink-photo");
    vi.mocked(shrinkPhoto).mockRejectedValue(new UnreadablePhotoError());
    renderPage();

    await screen.findByRole("button", { name: uploadPhoto });
    await userEvent.upload(
      screen.getByLabelText(t.choosePhoto),
      new File(["heic"], "IMG_0001.heic", { type: "image/heic" }),
    );

    expect(await screen.findByRole("alert")).toHaveTextContent(t.cantOpenPhoto);
  });

  it("photoButtonsWaitForWhoYouAre", async () => {
    stubFetch({ displayName: "Sam", hasPhoto: true, photoVersion: "1" });
    const realFetch = globalThis.fetch;
    // Every request waits until answer() lets them all through.
    const waiting: (() => void)[] = [];
    const answer = () => waiting.splice(0).forEach((go) => go());
    vi.stubGlobal(
      "fetch",
      vi.fn(
        (input: string, init: RequestInit = {}) =>
          new Promise<Response>((resolve) => {
            waiting.push(() => resolve(realFetch(input, init)));
          }),
      ),
    );
    renderPage();

    // Not "Add photo" first, then "Change photo" a moment later.
    expect(
      screen.queryByRole("button", { name: uploadPhoto }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: t.changePhoto }),
    ).not.toBeInTheDocument();
    await waitFor(() => expect(globalThis.fetch).toHaveBeenCalled());
    answer();

    expect(
      await screen.findByRole("button", { name: t.changePhoto }),
    ).toBeInTheDocument();
  });

  it("editingTheNameClearsSaved", async () => {
    stubFetch({ displayName: "Sam", hasPhoto: false });
    renderPage();

    const name = await screen.findByLabelText(t.nameLabel);
    await waitFor(() => expect(name).toHaveValue("Sam"));
    await userEvent.type(name, " R");
    await userEvent.click(saveNameButton());
    expect(await screen.findByText(t.saved)).toBeInTheDocument();

    await userEvent.type(name, "i");

    expect(screen.queryByText(t.saved)).not.toBeInTheDocument();
  });

  it("removePhotoEmptiesTheAvatar", async () => {
    const calls = stubFetch({
      displayName: "Sam Rivera",
      hasPhoto: true,
      photoVersion: "1",
    });
    const { container } = renderPage();

    await userEvent.click(
      await screen.findByRole("button", { name: t.removePhoto }),
    );

    await waitFor(() => expect(container.querySelector("img")).toBeNull());
    expect(calls.some((c) => c.method === "DELETE")).toBe(true);
    // The Remove button is gone; focus moves to Upload photo instead of the page.
    const add = screen.getByRole("button", { name: uploadPhoto });
    await waitFor(() => expect(add).toHaveFocus());
    expect(
      screen.queryByRole("button", { name: t.removePhoto }),
    ).not.toBeInTheDocument();
  });

  it("removeButtonOnTheAvatarRemovesThePhoto", async () => {
    const calls = stubFetch({
      displayName: "Sam Rivera",
      hasPhoto: true,
      photoVersion: "1",
    });
    const { container } = renderPage();

    const remove = await screen.findByRole("button", { name: t.removePhoto });
    expect(container.querySelector("img")).toHaveAttribute(
      "src",
      "/api/v1/people/p1/photo?v=1",
    );
    await userEvent.click(remove);

    await waitFor(() =>
      expect(calls.some((c) => c.method === "DELETE")).toBe(true),
    );
    const upload = await screen.findByRole("button", { name: uploadPhoto });
    await waitFor(() => expect(upload).toHaveFocus());
    expect(container.querySelector("img")).toBeNull();
    // With no photo there's nothing to remove.
    expect(
      screen.queryByRole("button", { name: t.removePhoto }),
    ).not.toBeInTheDocument();
  });

  it("uploadButtonSaysChangePhotoOnceThereIsOne", async () => {
    stubFetch({ displayName: "Sam", hasPhoto: false });
    vi.mocked(shrinkPhoto).mockResolvedValue(
      new Blob([new Uint8Array(10)], { type: "image/webp" }),
    );
    renderPage();

    await screen.findByRole("button", { name: uploadPhoto });
    expect(
      screen.queryByRole("button", { name: t.changePhoto }),
    ).not.toBeInTheDocument();
    await userEvent.upload(
      screen.getByLabelText(t.choosePhoto),
      new File(["x"], "me.jpg", { type: "image/jpeg" }),
    );

    expect(
      await screen.findByRole("button", { name: t.changePhoto }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: uploadPhoto }),
    ).not.toBeInTheDocument();
  });
});

describe("ProfileSettingsPage links", () => {
  it("aboutYouLinkJumpsToTheCard", async () => {
    stubFetch({ displayName: "Sam", hasPhoto: false });
    const scrollIntoView = vi.fn();
    Element.prototype.scrollIntoView = scrollIntoView;
    renderPage("/#about-you");
    const card = await screen.findByRole("region", { name: "About you" });
    await waitFor(() => expect(scrollIntoView).toHaveBeenCalled());
    expect(card).toHaveAttribute("id", "about-you");
    expect(card).toHaveFocus();
  });
});
