import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useId } from "react";
import { useNavigate } from "react-router";
import { FormError } from "@/components/Field";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { card, secondaryButton } from "@/components/styles";
import { signOut } from "@/features/households/api";
import { text } from "@/features/households/text";
import { ApiError } from "@/lib/api-client";
import { messageFor } from "@/lib/errors";
import { useMe } from "@/lib/me";
import {
  PasskeyCancelledError,
  PasskeyUnsupportedError,
  registerPasskey,
} from "@/lib/passkey";

const t = text.profile;

function passkeyMessage(error: unknown): string {
  if (error instanceof PasskeyCancelledError)
    return text.invite.passkeyCancelled;
  if (error instanceof PasskeyUnsupportedError) return text.invite.unsupported;
  if (error instanceof ApiError) return messageFor(error);
  return messageFor(null);
}

/**
 * Settings, Profile: who you are in every household (name and email), your passkeys, and sign
 * out. About you arrives with 5C.
 */
export function ProfileSettingsPage() {
  const me = useMe();
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const headingId = useId();
  const addPasskey = useMutation({ mutationFn: () => registerPasskey() });
  const signOutMutation = useMutation({
    mutationFn: signOut,
    onSuccess: async () => {
      queryClient.clear();
      await navigate("/login", { replace: true });
    },
  });

  const rows: [string, string][] = [
    [t.nameLabel, me.data?.displayName ?? ""],
    [t.emailLabel, me.data?.email ?? ""],
  ];

  return (
    <div>
      <PageTitle>{t.title}</PageTitle>
      <PageSubtitle>{t.subtitle}</PageSubtitle>
      <div className="mt-6 flex max-w-2xl flex-col gap-4">
        <section className={card} aria-label={t.title}>
          <dl className="divide-y divide-line">
            {rows.map(([label, value]) => (
              <div
                key={label}
                className="flex justify-between gap-4 px-4 py-3 text-[15px]"
              >
                <dt className="text-ink/70">{label}</dt>
                <dd className="min-w-0 truncate text-right">{value}</dd>
              </div>
            ))}
          </dl>
        </section>
        <section aria-labelledby={headingId} className={card}>
          <h2
            id={headingId}
            className="px-4 pt-3 pb-2 text-[15px] font-semibold"
          >
            {t.passkeysHeading}
          </h2>
          <div className="flex flex-col items-start gap-3 border-t border-line p-4">
            <p className="text-[15px] text-ink/70">{t.passkeysBody}</p>
            <button
              type="button"
              className={secondaryButton}
              disabled={addPasskey.isPending}
              onClick={() => addPasskey.mutate()}
            >
              {addPasskey.isPending ? t.adding : t.addPasskey}
            </button>
            <p aria-live="polite" className="text-sm">
              {addPasskey.isSuccess && t.added}
            </p>
            {addPasskey.isError && (
              <FormError message={passkeyMessage(addPasskey.error)} />
            )}
          </div>
        </section>
        <div>
          <button
            type="button"
            className={secondaryButton}
            disabled={signOutMutation.isPending}
            onClick={() => signOutMutation.mutate()}
          >
            {t.signOut}
          </button>
          {signOutMutation.isError && (
            <div className="mt-2">
              <FormError message={messageFor(signOutMutation.error)} />
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
