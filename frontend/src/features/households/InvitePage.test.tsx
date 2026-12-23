import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { InvitePage } from "@/features/households/InvitePage";
import { text } from "@/features/households/text";

type Call = { path: string; method: string; body: unknown };

const problem = (status: number, error: string) =>
  new Response(JSON.stringify({ status, error }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

const signedOut = () => problem(401, "unauthenticated");

const preview = () =>
  Response.json({
    householdName: "Rivera household",
    invitedBy: "Sam Rivera",
    role: "member",
  });

function stubFetch(handlers: Record<string, (call: Call) => Response>) {
  document.cookie = "XSRF-TOKEN=test-token";
  const calls: Call[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: string, init: RequestInit = {}) => {
      const call = {
        path: input,
        method: (init.method ?? "GET").toUpperCase(),
        body: typeof init.body === "string" ? JSON.parse(init.body) : null,
      };
      calls.push(call);
      const handler = handlers[input];
      if (!handler) throw new Error(`Unexpected fetch: ${input}`);
      return handler(call);
    }),
  );
  return calls;
}

function renderInvite(entry = "/invite#secret-token-123") {
  const router = createMemoryRouter(
    [
      { path: "/invite", element: <InvitePage /> },
      { path: "/", element: <p>Home page</p> },
    ],
    { initialEntries: [entry] },
  );
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return router;
}

async function fillAndSubmit() {
  await userEvent.type(
    await screen.findByLabelText(text.invite.nameLabel),
    "Alex",
  );
  await userEvent.type(
    screen.getByLabelText(text.invite.emailLabel),
    "alex@example.com",
  );
  await userEvent.click(
    screen.getByRole("button", { name: text.invite.submit }),
  );
}

beforeEach(() => {
  vi.stubGlobal("PublicKeyCredential", {
    parseRequestOptionsFromJSON: (options: unknown) => options,
    parseCreationOptionsFromJSON: (options: unknown) => options,
  });
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
  Reflect.deleteProperty(navigator, "credentials");
});

describe("InvitePage", () => {
  it("invitePageShowsHouseholdInviterAndRole", async () => {
    const calls = stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": preview,
    });
    renderInvite();

    expect(
      await screen.findByRole("heading", { name: "Join Rivera household" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Sam Rivera invited you as a member."),
    ).toBeInTheDocument();
    expect(screen.getByText(text.roleHints.member)).toBeInTheDocument();
    expect(screen.getByLabelText(text.invite.nameLabel)).toBeInTheDocument();
    const sent = calls.find((c) => c.path === "/api/v1/invites/preview");
    expect(sent).toEqual({
      path: "/api/v1/invites/preview",
      method: "POST",
      body: { token: "secret-token-123" },
    });
  });

  it("invitePageSaysYouveBeenInvitedWhenTheInviterLeft", async () => {
    stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": () =>
        Response.json({
          householdName: "Rivera household",
          invitedBy: null,
          role: "guest",
        }),
    });
    renderInvite();

    expect(
      await screen.findByText("You've been invited as a guest."),
    ).toBeInTheDocument();
    expect(screen.getByText(text.roleHints.guest)).toBeInTheDocument();
  });

  it("invalidPreviewShowsTheInvalidMessageAndNoForm", async () => {
    const calls = stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": () => problem(400, "invite_invalid"),
    });
    renderInvite();

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "This invite link isn't valid. Ask for a new one.",
    );
    expect(
      screen.queryByLabelText(text.invite.nameLabel),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: text.invite.submit }),
    ).not.toBeInTheDocument();
    // Nothing to try again: a bad link stays bad.
    expect(
      screen.queryByRole("button", { name: text.invite.tryAgain }),
    ).not.toBeInTheDocument();
    // Tried once: every bad try counts toward the attempt limit.
    expect(
      calls.filter((c) => c.path === "/api/v1/invites/preview"),
    ).toHaveLength(1);
  });

  it("previewThatFailedForAnotherReasonCanBeTriedAgain", async () => {
    let answers = 0;
    const calls = stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": () =>
        ++answers === 1 ? problem(503, "unavailable") : preview(),
    });
    renderInvite();

    await userEvent.click(
      await screen.findByRole("button", { name: text.invite.tryAgain }),
    );

    expect(
      await screen.findByLabelText(text.invite.nameLabel),
    ).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(
      calls.filter((c) => c.path === "/api/v1/invites/preview"),
    ).toHaveLength(2);
    expect(calls.at(-1)?.body).toEqual({ token: "secret-token-123" });
  });

  it("tooManyPreviewsSaysWaitAndShowsNoForm", async () => {
    stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": () => problem(429, "too_many_attempts"),
    });
    renderInvite();

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Too many tries. Wait a few minutes, then try again.",
    );
    expect(
      screen.queryByRole("button", { name: text.invite.submit }),
    ).not.toBeInTheDocument();
  });

  it("clearsTheTokenFromTheAddressBarAtOnceAndStillSendsIt", async () => {
    const calls = stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": preview,
      "/api/v1/invites/accept": () => problem(400, "invite_invalid"),
    });
    const router = renderInvite();

    // Cleared before anything is typed, so the token never sits in the address bar or history.
    expect(router.state.location.hash).toBe("");
    expect(router.state.location.pathname).toBe("/invite");

    await fillAndSubmit();
    await screen.findByRole("alert");
    const accept = calls.find((c) => c.path === "/api/v1/invites/accept");
    expect(accept?.body).toEqual({
      token: "secret-token-123",
      displayName: "Alex",
      email: "alex@example.com",
    });
  });

  it("showsTheSingleInvalidMessageOnInviteInvalid", async () => {
    stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": preview,
      "/api/v1/invites/accept": () => problem(400, "invite_invalid"),
    });
    renderInvite();

    await fillAndSubmit();

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "This invite link isn't valid. Ask for a new one.",
    );
  });

  it("showsTheInvalidMessageWhenTheLinkHasNoToken", async () => {
    stubFetch({ "/api/v1/me": signedOut });
    renderInvite("/invite");

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "This invite link isn't valid. Ask for a new one.",
    );
    expect(
      screen.queryByRole("button", { name: text.invite.submit }),
    ).not.toBeInTheDocument();
  });

  it("showsSignOutFirstWhenSignedInAsSomeoneElse", async () => {
    stubFetch({
      "/api/v1/me": () =>
        Response.json({
          id: "p9",
          displayName: "Jordan",
          email: "jordan@example.com",
          households: [],
        }),
      "/api/v1/invites/preview": preview,
      "/api/v1/invites/accept": () => problem(409, "sign_out_first"),
    });
    renderInvite();

    await userEvent.clear(await screen.findByLabelText(text.invite.emailLabel));
    await userEvent.type(
      screen.getByLabelText(text.invite.emailLabel),
      "alex@example.com",
    );
    await userEvent.click(
      screen.getByRole("button", { name: text.invite.submit }),
    );

    expect(
      await screen.findByRole("heading", { name: text.invite.signOutFirst }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: text.invite.signOut }),
    ).toBeInTheDocument();
  });

  it("signingOutFirstKeepsWhoInvitedYou", async () => {
    let signedIn = true;
    stubFetch({
      "/api/v1/me": () =>
        signedIn
          ? Response.json({
              id: "p9",
              displayName: "Jordan",
              email: "jordan@example.com",
              households: [],
            })
          : signedOut(),
      "/api/v1/invites/preview": preview,
      "/api/v1/invites/accept": () => problem(409, "sign_out_first"),
      "/logout": () => {
        signedIn = false;
        return new Response(null, { status: 204 });
      },
    });
    renderInvite();

    await userEvent.click(
      await screen.findByRole("button", { name: text.invite.submit }),
    );
    await userEvent.click(
      await screen.findByRole("button", { name: text.invite.signOut }),
    );

    expect(
      await screen.findByRole("heading", { name: "Join Rivera household" }),
    ).toBeInTheDocument();
    expect(screen.getByLabelText(text.invite.nameLabel)).toHaveValue("");
  });

  it("registersAPasskeyThenSignsInAndGoesHome", async () => {
    stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": preview,
      "/api/v1/invites/accept": () =>
        Response.json({ signInFirst: false, joined: false }),
      "/webauthn/register/options": () => Response.json({ challenge: "c1" }),
      "/webauthn/register": () => Response.json({ success: true }),
      "/webauthn/authenticate/options": () =>
        Response.json({ challenge: "c2" }),
      "/login/webauthn": () => Response.json({ authenticated: true }),
    });
    const credential = { toJSON: () => ({ id: "cred" }) };
    Object.defineProperty(navigator, "credentials", {
      value: {
        create: vi.fn().mockResolvedValue(credential),
        get: vi.fn().mockResolvedValue(credential),
      },
      configurable: true,
    });
    const router = renderInvite();

    await fillAndSubmit();

    expect(await screen.findByText("Home page")).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/");
  });

  // Signed in with a passkey for another login: the join still says "sign in first".
  it("saysSoWhenSignInWasWithAnotherLogin", async () => {
    stubFetch({
      "/api/v1/me": signedOut,
      "/api/v1/invites/preview": preview,
      "/api/v1/invites/accept": () =>
        Response.json({ signInFirst: true, joined: false }),
      "/webauthn/authenticate/options": () =>
        Response.json({ challenge: "c2" }),
      "/login/webauthn": () => Response.json({ authenticated: true }),
    });
    const credential = { toJSON: () => ({ id: "cred" }) };
    Object.defineProperty(navigator, "credentials", {
      value: { get: vi.fn().mockResolvedValue(credential) },
      configurable: true,
    });
    renderInvite();

    await fillAndSubmit();
    await userEvent.click(
      await screen.findByRole("button", { name: text.invite.signIn }),
    );

    expect(await screen.findByRole("alert")).toHaveTextContent(
      text.invite.signedInAsOther("alex@example.com"),
    );
  });
});
