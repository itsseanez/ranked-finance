import { useMutation } from "@tanstack/react-query";
import { Camera, ImagePlus, KeyRound, LogOut, X } from "lucide-react";
import {
  useEffect,
  useId,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import { Field, FormError } from "@/components/Field";
import { PageTitle } from "@/components/PageTitle";
import { ABOUT_YOU_ID } from "@/lib/card-links";
import { useScrollToHash } from "@/lib/use-scroll-to-hash";
import { card, inputClass, primaryButton } from "@/components/styles";
import {
  useAboutYou,
  useRemovePhoto,
  useRename,
  useSaveAboutYou,
  useUploadPhoto,
  type AboutYou,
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
import { parseMoneyInput } from "@/lib/money";
import {
  PasskeyCancelledError,
  PasskeyUnsupportedError,
  registerPasskey,
} from "@/lib/passkey";
import { groupChip, usePeers, yearIn } from "@/lib/peers";
import { personPhotoUrl } from "@/lib/person-photo";
import { useSignOut } from "@/lib/sign-out";

const t = text.profile;

const NAME_MAX = 60;

/** A compact bordered button with an icon, like Sure's "Upload photo". */
const outlineButton =
  "inline-flex items-center justify-center gap-2 rounded-lg border border-line bg-card px-3 py-2 text-sm font-medium hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";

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

/** One card on the page: a title, a muted line under it, then its content. */
function Section({
  heading,
  subtitle,
  id,
  children,
}: {
  heading: string;
  subtitle?: string;
  /** A link target (`#about-you`): the card can then take focus when a link jumps to it. */
  id?: string;
  children: ReactNode;
}) {
  const headingId = useId();
  return (
    <section
      id={id}
      tabIndex={id ? -1 : undefined}
      aria-labelledby={headingId}
      className={`${card} flex scroll-mt-4 flex-col gap-4 p-4 focus:outline-none`}
    >
      <div>
        <h2 id={headingId} className="text-lg font-medium">
          {heading}
        </h2>
        {subtitle && <p className="mt-1 text-sm text-ink/70">{subtitle}</p>}
      </div>
      {children}
    </section>
  );
}

/**
 * Your photo, centered at the top of the card: shrunk in the browser to a 256×256 square, then
 * sent. An empty dashed circle invites one; a photo gets a small × to remove it.
 */
function PhotoField({ me }: { me: Me | undefined }) {
  const hintId = useId();
  const input = useRef<HTMLInputElement>(null);
  const chooseButton = useRef<HTMLButtonElement>(null);
  const upload = useUploadPhoto();
  const remove = useRemovePhoto();
  const [error, setError] = useState<unknown>(null);
  const [shrinking, setShrinking] = useState(false);
  // What just finished, so focus can go back to the photo button once it's enabled again.
  const [done, setDone] = useState<"uploaded" | "removed" | null>(null);
  // The photo URL that failed to load, so the circle shows empty instead of a broken image.
  const [failed, setFailed] = useState<string | null>(null);
  const busy = shrinking || upload.isPending || remove.isPending;
  const photoUrl = me ? personPhotoUrl(me) : null;
  const showPhoto = photoUrl !== null && failed !== photoUrl;

  // The button is disabled while busy, which drops focus; the × disappears once it works.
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

  const circle =
    "grid size-[104px] place-items-center overflow-hidden rounded-full md:size-24";

  return (
    <div className="flex flex-col items-center gap-4 text-center">
      <div className="relative">
        {/* Decorative: the buttons below say what it is and what to do. */}
        {showPhoto ? (
          <span className={`${circle} bg-ink/5`} aria-hidden>
            <img
              src={photoUrl}
              alt=""
              className="size-full object-cover"
              onError={() => setFailed(photoUrl)}
            />
          </span>
        ) : (
          <span
            className={`${circle} bg-ink/5 ${me ? "border-2 border-dashed border-ink/30 text-ink/60" : ""}`}
            aria-hidden
          >
            {me && <ImagePlus className="size-7" />}
          </span>
        )}
        {me?.hasPhoto && (
          <button
            type="button"
            aria-label={t.removePhoto}
            disabled={busy}
            onClick={removePhoto}
            className="absolute right-0 bottom-0 grid size-8 place-items-center rounded-full border border-line bg-card text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60"
          >
            <X className="size-4" aria-hidden />
          </button>
        )}
      </div>
      <div className="flex flex-col items-center gap-2">
        {/* Shown once we know whether there's a photo, so "Upload" never flashes before "Change". */}
        {me && (
          <button
            ref={chooseButton}
            type="button"
            className={outlineButton}
            disabled={busy}
            aria-describedby={hintId}
            onClick={() => input.current?.click()}
          >
            <Camera className="size-4" aria-hidden />
            {shrinking || upload.isPending ? (
              t.uploading
            ) : me.hasPhoto ? (
              t.changePhoto
            ) : (
              <span>
                {t.addPhoto} <span className="text-ink/70">{t.optional}</span>
              </span>
            )}
          </button>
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
    <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
      <Field label={t.emailLabel} hint={t.emailHint}>
        {(props) => (
          <input
            {...props}
            className={`${inputClass} bg-ink/5 text-ink/70`}
            value={me.email ?? ""}
            type="email"
            readOnly
          />
        )}
      </Field>
      <Field
        label={t.nameLabel}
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
      <FormError message={requestError} />
      <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-end">
        <p aria-live="polite" className="text-sm">
          {rename.isSuccess && t.saved}
        </p>
        <button
          type="submit"
          className={`${primaryButton} w-full sm:w-auto`}
          disabled={rename.isPending}
        >
          {rename.isPending ? t.saving : t.save}
        </button>
      </div>
    </form>
  );
}

const EARLIEST_BIRTH_YEAR = 1900;

/**
 * Your About you: birth year, sex, living situation, and yearly income before tax, with the group
 * your household is compared with (the server's pick of reference person). Everyone in your
 * household can see these; only you change them.
 */
function AboutYouForm({
  about,
  timeZone,
}: {
  about: AboutYou;
  timeZone: string | null | undefined;
}) {
  const save = useSaveAboutYou();
  const thisYear = yearIn(timeZone);
  // The server picks the reference person and whether it's a couple; Canada has no group.
  const peers = usePeers().data;
  const group = peers && !peers.usOnly ? peers.requested : undefined;
  const [birthYear, setBirthYear] = useState(
    about.birthYear == null ? "" : String(about.birthYear),
  );
  const [sex, setSex] = useState(about.sex ?? "");
  const [living, setLiving] = useState(about.livingSituation ?? "");
  const [income, setIncome] = useState(about.grossIncomeYearly ?? "");
  const [incomeInvalid, setIncomeInvalid] = useState(false);

  const fields = fieldErrors(save.error);
  const requestError =
    save.isError && Object.keys(fields).length === 0
      ? messageFor(save.error)
      : null;

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    save.reset();
    // A negative amount goes to the server, which names the field; text that isn't money can't.
    const grossIncomeYearly =
      income.trim() === "" ? undefined : parseMoneyInput(income);
    if (grossIncomeYearly === null) {
      setIncomeInvalid(true);
      return;
    }
    save.mutate({
      // Anything typed that isn't a year goes to the server as is, so it names the field.
      birthYear: birthYear.trim() === "" ? undefined : Number(birthYear.trim()),
      sex: sex || undefined,
      livingSituation: living || undefined,
      grossIncomeYearly,
    });
  };

  return (
    <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
      <Field label={t.birthYearLabel} error={fields.birthYear}>
        {(props) => (
          <input
            {...props}
            className={inputClass}
            type="number"
            inputMode="numeric"
            min={EARLIEST_BIRTH_YEAR}
            max={thisYear}
            value={birthYear}
            onChange={(e) => {
              setBirthYear(e.target.value);
              save.reset();
            }}
          />
        )}
      </Field>
      <Field label={t.sexLabel} error={fields.sex}>
        {(props) => (
          <select
            {...props}
            className={inputClass}
            value={sex}
            onChange={(e) => {
              setSex(e.target.value);
              save.reset();
            }}
          >
            <option value="male">{t.sexes.male}</option>
            <option value="female">{t.sexes.female}</option>
            <option value="">{t.sexes.none}</option>
          </select>
        )}
      </Field>
      <Field label={t.livingLabel} error={fields.livingSituation}>
        {(props) => (
          <select
            {...props}
            className={inputClass}
            value={living}
            onChange={(e) => {
              setLiving(e.target.value);
              save.reset();
            }}
          >
            <option value="">{t.livingSituations.none}</option>
            <option value="alone">{t.livingSituations.alone}</option>
            <option value="partner">{t.livingSituations.partner}</option>
            <option value="parents">{t.livingSituations.parents}</option>
            <option value="other">{t.livingSituations.other}</option>
          </select>
        )}
      </Field>
      <Field
        label={`${t.incomeLabel} ${t.optional}`}
        hint={t.incomeHint}
        error={incomeInvalid ? t.incomeInvalid : fields.grossIncomeYearly}
      >
        {(props) => (
          <input
            {...props}
            className={inputClass}
            inputMode="decimal"
            autoComplete="off"
            value={income}
            onChange={(e) => {
              setIncome(e.target.value);
              setIncomeInvalid(false);
              save.reset();
            }}
          />
        )}
      </Field>
      {group && (
        <p className="text-sm text-ink/70">
          {t.groupLine(groupChip(group), peers?.referenceName ?? null)}
        </p>
      )}
      <FormError message={requestError} />
      <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-end">
        <p aria-live="polite" className="text-sm">
          {save.isSuccess && t.saved}
        </p>
        <button
          type="submit"
          className={`${primaryButton} w-full sm:w-auto`}
          disabled={save.isPending}
        >
          {save.isPending ? t.saving : t.save}
        </button>
      </div>
    </form>
  );
}

/**
 * Settings, Profile, laid out like Sure's: a Personal card (a centered photo, email, and name), an
 * About you card, a Passkeys card, and a Sign out row.
 */
export function ProfileSettingsPage() {
  const me = useMe();
  const signOutHeadingId = useId();
  const addPasskey = useMutation({ mutationFn: () => registerPasskey() });
  const signOutMutation = useSignOut();
  const about = useAboutYou();
  // Ranks' "Edit about you" links here with #about-you: jump to it once it's drawn.
  useScrollToHash(about.data != null);

  return (
    <div>
      <PageTitle>{t.title}</PageTitle>
      <div className="mt-6 flex max-w-4xl flex-col gap-4">
        <Section heading={t.personalHeading} subtitle={t.personalSubtitle}>
          <PhotoField me={me.data} />
          {/* Keyed by the person, so the field starts from their saved name once it loads. */}
          {me.data && <NameForm key={me.data.id} me={me.data} />}
        </Section>
        <Section
          id={ABOUT_YOU_ID}
          heading={t.aboutHeading}
          subtitle={t.aboutSubtitle}
        >
          {about.isError && <FormError message={messageFor(about.error)} />}
          {about.data && (
            <AboutYouForm about={about.data} timeZone={me.data?.timeZone} />
          )}
        </Section>
        <Section heading={t.passkeysHeading} subtitle={t.passkeysBody}>
          <div className="flex flex-col items-start gap-3">
            <button
              type="button"
              className={outlineButton}
              disabled={addPasskey.isPending}
              onClick={() => addPasskey.mutate()}
            >
              <KeyRound className="size-4" aria-hidden />
              {addPasskey.isPending ? t.adding : t.addPasskey}
            </button>
            <p aria-live="polite" className="text-sm empty:hidden">
              {addPasskey.isSuccess && t.added}
            </p>
            {addPasskey.isError && (
              <FormError message={passkeyMessage(addPasskey.error)} />
            )}
          </div>
        </Section>
        <section
          aria-labelledby={signOutHeadingId}
          className={`${card} flex flex-col gap-3 p-4 sm:flex-row sm:items-center sm:justify-between`}
        >
          <div>
            <h2 id={signOutHeadingId} className="text-lg font-medium">
              {t.signOutHeading}
            </h2>
            <p className="mt-1 text-sm text-ink/70">{t.signOutBody}</p>
            {signOutMutation.isError && (
              <div className="mt-2">
                <FormError message={messageFor(signOutMutation.error)} />
              </div>
            )}
          </div>
          <button
            type="button"
            className={`${outlineButton} shrink-0`}
            disabled={signOutMutation.isPending}
            onClick={() => signOutMutation.mutate()}
          >
            <LogOut className="size-4" aria-hidden />
            {t.signOut}
          </button>
        </section>
      </div>
    </div>
  );
}
