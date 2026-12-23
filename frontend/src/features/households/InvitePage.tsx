import { useQuery, useQueryClient } from "@tanstack/react-query";
import { useLayoutEffect, useState, type FormEvent } from "react";
import { useLocation, useNavigate } from "react-router";
import { Field, FormError } from "@/components/Field";
import {
  inputClass,
  primaryButton,
  secondaryButton,
} from "@/components/styles";
import { Wordmark } from "@/components/Wordmark";
import { acceptInvite, previewInvite } from "@/features/households/api";
import { text } from "@/features/households/text";
import { ApiError } from "@/lib/api-client";
import { fieldErrors, messageFor } from "@/lib/errors";
import { startOverInHousehold } from "@/lib/household-session";
import { meQueryKey, useMe } from "@/lib/me";
import {
  assertPasskeysSupported,
  loginWithPasskey,
  PasskeyCancelledError,
  PasskeyUnsupportedError,
  registerPasskey,
} from "@/lib/passkey";
import { signOut } from "@/lib/sign-out";

type Step =
  "form" | "sign-in-first" | "sign-out-first" | "signed-up" | "invalid";

const t = text.invite;

/** Signed in, but with another login's passkey: the invite's email still asks to sign in. */
class SignedInAsOtherError extends Error {
  constructor() {
    super("Signed in as a different login than the invite's email.");
    this.name = "SignedInAsOtherError";
  }
}

function acceptMessage(error: unknown, email: string): string {
  if (error instanceof SignedInAsOtherError) return t.signedInAsOther(email);
  if (error instanceof PasskeyCancelledError) return t.passkeyCancelled;
  if (error instanceof PasskeyUnsupportedError) return t.unsupported;
  if (error instanceof ApiError && error.code === "conflict")
    return t.alreadyMember;
  if (error instanceof ApiError && error.code) return messageFor(error);
  return t.failed;
}

/**
 * Opening an invite link (`/invite#<token>`), outside the signed-in shell. The token rides in the
 * hash, which browsers never send to a server; it's read once and cleared from the address bar at
 * once, so it never stays in history. The page first asks who invited you, to which household, and
 * as what (the preview doesn't use the invite); a bad link shows the one invalid message. Then:
 *
 * - A new person enters their name and email, which starts an invite session; they create a
 *   passkey, sign in with it, and land on Home.
 * - An email that already has a login: sign in with that passkey, and the same token is sent again.
 * - Signed in as someone else: "Sign out first".
 */
export function InvitePage() {
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  // Read before the effect below clears it; kept only in memory.
  const [token] = useState(() => location.hash.replace(/^#/, ""));
  const me = useMe();
  const [step, setStep] = useState<Step>(token ? "form" : "invalid");
  const [name, setName] = useState("");
  const [email, setEmail] = useState("");
  const [prefilled, setPrefilled] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [busy, setBusy] = useState(false);
  // Asked once: every bad token counts toward the server's attempt limit, so no automatic retries
  // (a failure other than a bad link offers Try again). The token stays out of the query key, so it
  // isn't kept anywhere else.
  const preview = useQuery({
    queryKey: ["invite-preview"],
    queryFn: () => previewInvite(token),
    enabled: Boolean(token),
    retry: false,
    staleTime: Infinity,
    gcTime: 0,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
  const previewFailed =
    preview.error instanceof ApiError &&
    preview.error.code === "invite_invalid";

  // A layout effect: the hash is gone before the page paints or sends its first request.
  useLayoutEffect(() => {
    if (!location.hash) return;
    void navigate(
      { pathname: location.pathname, search: location.search, hash: "" },
      { replace: true },
    );
  }, [location.hash, location.pathname, location.search, navigate]);

  // Signed in already: fill in who they are (the email must match the invite's person).
  if (me.data && !prefilled) {
    setPrefilled(true);
    setName(me.data.displayName ?? "");
    setEmail(me.data.email ?? "");
  }

  const goHome = () =>
    startOverInHousehold(queryClient, (to) => void navigate(to));

  async function run(action: () => Promise<void>) {
    setError(null);
    setBusy(true);
    try {
      await action();
    } catch (caught) {
      if (caught instanceof ApiError && caught.code === "invite_invalid") {
        setStep("invalid");
      } else if (
        caught instanceof ApiError &&
        caught.code === "sign_out_first"
      ) {
        setStep("sign-out-first");
      } else {
        setError(caught);
      }
    } finally {
      setBusy(false);
    }
  }

  const accept = () =>
    acceptInvite({ token, displayName: name.trim(), email: email.trim() });

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    void run(async () => {
      const answer = await accept();
      if (answer.joined) {
        await goHome();
        return;
      }
      if (answer.signInFirst) {
        setStep("sign-in-first");
        return;
      }
      // An invite session: it can only register a passkey. Then sign in with it.
      assertPasskeysSupported();
      await registerPasskey();
      try {
        await loginWithPasskey();
      } catch {
        // The person exists now and the invite is used; signing in is all that's left.
        setStep("signed-up");
        return;
      }
      queryClient.removeQueries({ queryKey: meQueryKey });
      await goHome();
    });
  };

  const signInAfterSignUp = () =>
    void run(async () => {
      await loginWithPasskey();
      queryClient.removeQueries({ queryKey: meQueryKey });
      await goHome();
    });

  const signInThenJoin = () =>
    void run(async () => {
      await loginWithPasskey();
      queryClient.removeQueries({ queryKey: meQueryKey });
      const answer = await accept();
      if (answer.joined) await goHome();
      else if (answer.signInFirst) throw new SignedInAsOtherError();
    });

  const signOutThenRetry = () =>
    void run(async () => {
      await signOut();
      queryClient.clear();
      setPrefilled(true);
      setName("");
      setEmail("");
      setStep("form");
    });

  const errors = fieldErrors(error);
  const message =
    error && Object.keys(errors).length === 0
      ? acceptMessage(error, email.trim())
      : null;

  return (
    <main className="flex min-h-screen items-center justify-center px-6">
      <div className="w-full max-w-sm">
        <p className="text-3xl">
          <Wordmark />
        </p>
        {(step === "invalid" || (step === "form" && preview.isError)) && (
          <>
            <h1 className="mt-6 text-2xl font-semibold">{t.title}</h1>
            <p role="alert" className="mt-3 text-[15px] text-debt">
              {step === "invalid" || previewFailed
                ? t.invalid
                : messageFor(preview.error)}
            </p>
            {step === "form" && !previewFailed && (
              <button
                type="button"
                className={`${secondaryButton} mt-6 w-full`}
                disabled={preview.isFetching}
                onClick={() => void preview.refetch()}
              >
                {t.tryAgain}
              </button>
            )}
          </>
        )}
        {step === "form" && preview.isPending && (
          <p aria-live="polite" className="mt-6 text-ink/70">
            {t.checking}
          </p>
        )}
        {step === "form" && preview.data && (
          <>
            <h1 className="mt-6 text-2xl font-semibold">
              {t.joinTitle(preview.data.householdName ?? "")}
            </h1>
            <p className="mt-2">
              {t.invitedBy(
                preview.data.invitedBy ?? null,
                preview.data.role ?? "member",
              )}
            </p>
            <p className="mt-1 text-sm text-ink/70">
              {text.roleHints[preview.data.role ?? "member"]}
            </p>
            <p className="mt-4 text-ink/70">{t.subtitle}</p>
            <form
              noValidate
              onSubmit={onSubmit}
              className="mt-6 flex flex-col gap-4"
            >
              <Field label={t.nameLabel} error={errors.displayName}>
                {(props) => (
                  <input
                    {...props}
                    className={inputClass}
                    value={name}
                    autoComplete="name"
                    maxLength={60}
                    required
                    onChange={(e) => setName(e.target.value)}
                  />
                )}
              </Field>
              <Field label={t.emailLabel} error={errors.email}>
                {(props) => (
                  <input
                    {...props}
                    type="email"
                    className={inputClass}
                    value={email}
                    autoComplete="email"
                    maxLength={100}
                    required
                    onChange={(e) => setEmail(e.target.value)}
                  />
                )}
              </Field>
              <button
                type="submit"
                className={`${primaryButton} w-full`}
                disabled={busy}
              >
                {busy ? t.working : t.submit}
              </button>
            </form>
          </>
        )}
        {step === "sign-in-first" && (
          <>
            <h1 className="mt-6 text-2xl font-semibold">
              {t.signInFirstTitle}
            </h1>
            <p className="mt-2 text-ink/70">{t.signInFirst}</p>
            <button
              type="button"
              className={`${primaryButton} mt-6 w-full`}
              onClick={signInThenJoin}
              disabled={busy}
            >
              {t.signIn}
            </button>
          </>
        )}
        {step === "signed-up" && (
          <>
            <h1 className="mt-6 text-2xl font-semibold">{t.title}</h1>
            <p className="mt-2 text-ink/70">{t.passkeyCreatedSignInFailed}</p>
            <button
              type="button"
              className={`${primaryButton} mt-6 w-full`}
              onClick={signInAfterSignUp}
              disabled={busy}
            >
              {t.signIn}
            </button>
          </>
        )}
        {step === "sign-out-first" && (
          <>
            <h1 className="mt-6 text-2xl font-semibold">{t.signOutFirst}</h1>
            <p className="mt-2 text-ink/70">{t.signOutFirstBody}</p>
            <button
              type="button"
              className={`${secondaryButton} mt-6 w-full`}
              onClick={signOutThenRetry}
              disabled={busy}
            >
              {t.signOut}
            </button>
          </>
        )}
        {message && (
          <div className="mt-4">
            <FormError message={message} />
          </div>
        )}
      </div>
    </main>
  );
}
