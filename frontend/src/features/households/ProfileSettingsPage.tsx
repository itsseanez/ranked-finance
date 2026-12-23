import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useEffect, useId, useRef, useState, type FormEvent } from "react";
import { useNavigate } from "react-router";
import { Avatar } from "@/components/Avatar";
import { Field, FormError } from "@/components/Field";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import {
  card,
  inputClass,
  primaryButton,
  secondaryButton,
} from "@/components/styles";
import {
  signOut,
  useRemovePhoto,
  useRename,
  useUploadPhoto,
} from "@/features/households/api";
import {
  NotAnImageError,
  shrinkPhoto,
  UnreadablePhotoError,
} from "@/features/households/shrink-photo";
import { text } from "@/features/households/text";
import { ApiError } from "@/lib/api-client";
import { fieldErrors, messageFor } from "@/lib/errors";
import { useMe, type Me } from "@/lib/me";
import {
  PasskeyCancelledError,
  PasskeyUnsupportedError,
  registerPasskey,
} from "@/lib/passkey";
import { personPhotoUrl } from "@/lib/person-photo";

const t = text.profile;

const NAME_MAX = 60;

function passkeyMessage(error: unknown): string {
  if (error instanceof PasskeyCancelledError)
    return text.invite.passkeyCancelled;
  if (error instanceof PasskeyUnsupportedError) return text.invite.unsupported;
  if (error instanceof ApiError) return messageFor(error);
  return messageFor(null);
}

/**
 * Why a photo didn't upload: not an image, one the browser can't open, the server's reason, or no
 * answer at all.
 */
function photoMessage(error: unknown): string {
  if (error instanceof NotAnImageError) return t.notAnImage;
  if (error instanceof UnreadablePhotoError) return t.cantOpenPhoto;
  const fields = fieldErrors(error);
  if (fields.photo) return fields.photo;
  if (error instanceof ApiError && error.code) return messageFor(error);
  return t.uploadFailed;
}

/** Your photo: shrunk in the browser to a 256×256 square, then sent. */
function PhotoSection({ me }: { me: Me | undefined }) {
  const headingId = useId();
  const hintId = useId();
  const input = useRef<HTMLInputElement>(null);
  const chooseButton = useRef<HTMLButtonElement>(null);
  const upload = useUploadPhoto();
  const remove = useRemovePhoto();
  const [error, setError] = useState<unknown>(null);
  const [shrinking, setShrinking] = useState(false);
  // What just finished, so focus can go back to the photo button once it's enabled again.
  const [done, setDone] = useState<"uploaded" | "removed" | null>(null);
  const busy = shrinking || upload.isPending || remove.isPending;
  const name = me?.displayName ?? "";

  // The button is disabled while busy, which drops focus; Remove disappears once it works.
  useEffect(() => {
    if (done && !busy) chooseButton.current?.focus();
  }, [done, busy]);

  async function choose(file: File | undefined) {
    if (!file) return;
    setError(null);
    setDone(null);
    setShrinking(true);
    try {
      const photo = await shrinkPhoto(file);
      setShrinking(false);
      await upload.mutateAsync(photo);
      setDone("uploaded");
    } catch (caught) {
      setError(caught);
    } finally {
      setShrinking(false);
    }
  }

  function removePhoto() {
    setError(null);
    setDone(null);
    remove.mutate(undefined, {
      onError: setError,
      onSuccess: () => setDone("removed"),
    });
  }

  return (
    <section aria-labelledby={headingId} className={card}>
      <h2 id={headingId} className="px-4 pt-3 pb-2 text-[15px] font-semibold">
        {t.photoHeading}
      </h2>
      <div className="flex flex-wrap items-center gap-4 border-t border-line p-4">
        {me && <Avatar name={name} photoUrl={personPhotoUrl(me)} size="lg" />}
        <div className="flex flex-col items-start gap-2">
          {/* Shown once we know whether there's a photo, so "Add" never flashes before "Change". */}
          {me && (
            <div className="flex flex-wrap gap-2">
              <button
                ref={chooseButton}
                type="button"
                className={secondaryButton}
                disabled={busy}
                aria-describedby={hintId}
                onClick={() => input.current?.click()}
              >
                {shrinking || upload.isPending
                  ? t.uploading
                  : me.hasPhoto
                    ? t.changePhoto
                    : t.addPhoto}
              </button>
              {me.hasPhoto && (
                <button
                  type="button"
                  className={secondaryButton}
                  disabled={busy}
                  onClick={removePhoto}
                >
                  {t.removePhoto}
                </button>
              )}
            </div>
          )}
          <p id={hintId} className="text-xs text-ink/70">
            {t.photoHint}
          </p>
          {/* Opened by the button above; out of the tab order so keyboard users meet one control. */}
          <input
            ref={input}
            type="file"
            accept="image/*"
            className="sr-only"
            tabIndex={-1}
            aria-label={t.choosePhoto}
            onChange={(event) => {
              const file = event.target.files?.[0];
              // Cleared so choosing the same file again still fires a change.
              event.target.value = "";
              void choose(file);
            }}
          />
          <output aria-live="polite" className="sr-only">
            {done === "uploaded" && t.photoUpdated}
          </output>
          {error ? <FormError message={photoMessage(error)} /> : null}
        </div>
      </div>
    </section>
  );
}

/** Your name, as everyone in your households sees it. */
function NameForm({ me }: { me: Me }) {
  const rename = useRename();
  const [name, setName] = useState(me.displayName ?? "");
  const [blank, setBlank] = useState(false);

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    const trimmed = name.trim();
    rename.reset();
    if (!trimmed) {
      setBlank(true);
      return;
    }
    setBlank(false);
    rename.mutate(trimmed, {
      onSuccess: (saved) => setName(saved.displayName ?? trimmed),
    });
  };

  const fields = fieldErrors(rename.error);
  const requestError =
    rename.isError && Object.keys(fields).length === 0
      ? messageFor(rename.error)
      : null;

  return (
    <form noValidate onSubmit={onSubmit} className="flex flex-col gap-3 p-4">
      <Field
        label={t.nameLabel}
        hint={t.nameHint}
        error={blank ? t.nameRequired : fields.displayName}
      >
        {(props) => (
          <input
            {...props}
            className={inputClass}
            value={name}
            autoComplete="name"
            maxLength={NAME_MAX}
            required
            onChange={(e) => {
              setName(e.target.value);
              // "Saved." describes the name that was saved, not this one.
              rename.reset();
            }}
          />
        )}
      </Field>
      <div className="flex items-center gap-3">
        <button
          type="submit"
          className={primaryButton}
          disabled={rename.isPending}
        >
          {rename.isPending ? t.saving : t.save}
        </button>
        <p aria-live="polite" className="text-sm">
          {rename.isSuccess && t.saved}
        </p>
      </div>
      <FormError message={requestError} />
    </form>
  );
}

/**
 * Settings, Profile: who you are in every household (photo, name, and email), your passkeys, and
 * sign out. About you arrives with 5C.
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

  return (
    <div>
      <PageTitle>{t.title}</PageTitle>
      <PageSubtitle>{t.subtitle}</PageSubtitle>
      <div className="mt-6 flex max-w-2xl flex-col gap-4">
        <PhotoSection me={me.data} />
        <section className={card} aria-label={t.title}>
          {/* Keyed by the person, so the field starts from their saved name once it loads. */}
          {me.data && <NameForm key={me.data.id} me={me.data} />}
          <dl className="border-t border-line">
            <div className="flex justify-between gap-4 px-4 py-3 text-[15px]">
              <dt className="text-ink/70">{t.emailLabel}</dt>
              <dd className="min-w-0 truncate text-right">
                {me.data?.email ?? ""}
              </dd>
            </div>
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
