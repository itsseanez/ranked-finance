import { Plus } from "lucide-react";
import {
  useEffect,
  useId,
  useRef,
  useState,
  type FormEvent,
  type ReactNode,
} from "react";
import { Avatar } from "@/components/Avatar";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import {
  accentButton,
  badge,
  card,
  dangerButton,
  inputClass,
  primaryButton,
  secondaryButton,
  smallButton,
} from "@/components/styles";
import {
  roles,
  useChangeRole,
  useHousehold,
  useInvites,
  useRemovePerson,
  useFreshInviteLink,
  useRevokeInvite,
  useSwitchHousehold,
  useUpdateHousehold,
  type HouseholdDetails,
  type PendingInvite,
  type Person,
  type Role,
} from "@/features/households/api";
import { DeleteHouseholdDialog } from "@/features/households/DeleteHouseholdDialog";
import { InviteDialog } from "@/features/households/InviteDialog";
import { LeaveDialog } from "@/features/households/LeaveDialog";
import { NewHouseholdDialog } from "@/features/households/NewHouseholdDialog";
import { text } from "@/features/households/text";
import { detailedMessageFor, fieldErrors, messageFor } from "@/lib/errors";
import { useMe } from "@/lib/me";
import { formatMoney } from "@/lib/money";
import { yearIn } from "@/lib/peers";
import { personPhotoUrl } from "@/lib/person-photo";

const t = text.settings;

function Section({
  title,
  action,
  children,
}: {
  title: string;
  action?: ReactNode;
  children: ReactNode;
}) {
  const headingId = useId();
  return (
    <section aria-labelledby={headingId} className={card}>
      <div className="flex items-center justify-between gap-3 px-4 pt-3 pb-2">
        <h2 id={headingId} className="text-[15px] font-semibold">
          {title}
        </h2>
        {action}
      </div>
      <div className="border-t border-line">{children}</div>
    </section>
  );
}

/** Every IANA zone this browser knows, with the household's own first if it isn't one of them. */
function timeZones(current: string | undefined): string[] {
  const all = Intl.supportedValuesOf("timeZone");
  return current && !all.includes(current) ? [current, ...all] : all;
}

type Country = keyof typeof t.countries;

const countries = Object.keys(t.countries) as Country[];

/** The reference person shown: the one an admin chose, else the fallback the server applied. */
function referenceOf(household: HouseholdDetails): string {
  return household.referenceUserId ?? household.effectiveReferenceUserId ?? "";
}

/** Who may be the reference person: admins and members, not guests (who own no money here). */
function referenceCandidates(household: HouseholdDetails): Person[] {
  return (household.people ?? []).filter((p) => p.role !== "guest");
}

/**
 * Admins: the name, time zone, country, and reference person, editable; the home currency is fixed
 * at creation.
 */
function DetailsForm({ household }: { household: HouseholdDetails }) {
  const update = useUpdateHousehold();
  const [name, setName] = useState(household.name ?? "");
  const [timeZone, setTimeZone] = useState(household.timeZone ?? "");
  const [country, setCountry] = useState(household.country ?? "US");
  const [reference, setReference] = useState(referenceOf(household));
  const errors = fieldErrors(update.error);
  const changed =
    name.trim() !== (household.name ?? "") ||
    timeZone !== (household.timeZone ?? "") ||
    country !== (household.country ?? "US") ||
    reference !== referenceOf(household);

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    update.mutate({
      name: name.trim() !== household.name ? name.trim() : undefined,
      timeZone: timeZone !== household.timeZone ? timeZone : undefined,
      country: country !== household.country ? country : undefined,
      referenceUserId:
        reference && reference !== referenceOf(household)
          ? reference
          : undefined,
    });
  };

  return (
    <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4 p-4">
      <Field label={t.nameLabel} error={errors.name}>
        {(props) => (
          <input
            {...props}
            className={inputClass}
            value={name}
            maxLength={100}
            required
            onChange={(e) => setName(e.target.value)}
          />
        )}
      </Field>
      <Field
        label={t.timeZoneLabel}
        hint={t.timeZoneHint}
        error={errors.timeZone}
      >
        {(props) => (
          <select
            {...props}
            className={inputClass}
            value={timeZone}
            onChange={(e) => setTimeZone(e.target.value)}
          >
            {!timeZone && <option value="">{t.chooseTimeZone}</option>}
            {timeZones(household.timeZone).map((zone) => (
              <option key={zone} value={zone}>
                {zone.replaceAll("_", " ")}
              </option>
            ))}
          </select>
        )}
      </Field>
      <Field label={t.currencyLabel} hint={t.currencyHint}>
        {(props) => (
          <input
            {...props}
            readOnly
            className={`${inputClass} bg-page`}
            value={household.homeCurrency ?? ""}
          />
        )}
      </Field>
      <Field label={t.countryLabel} hint={t.countryHint} error={errors.country}>
        {(props) => (
          <select
            {...props}
            className={inputClass}
            value={country}
            onChange={(e) => setCountry(e.target.value)}
          >
            {countries.map((c) => (
              <option key={c} value={c}>
                {t.countries[c]}
              </option>
            ))}
          </select>
        )}
      </Field>
      <Field
        label={t.referenceLabel}
        hint={t.referenceHint}
        error={errors.referenceUserId}
      >
        {(props) => (
          <select
            {...props}
            className={inputClass}
            value={reference}
            onChange={(e) => setReference(e.target.value)}
          >
            {referenceCandidates(household).map((p) => (
              <option key={p.id} value={p.id}>
                {p.displayName}
              </option>
            ))}
          </select>
        )}
      </Field>
      {update.isError && Object.keys(errors).length === 0 && (
        <FormError message={messageFor(update.error)} />
      )}
      <div className="flex items-center gap-3">
        <button
          type="submit"
          className={primaryButton}
          disabled={!changed || update.isPending}
        >
          {update.isPending ? t.saving : t.save}
        </button>
        <p aria-live="polite" className="text-sm text-ink/70">
          {update.isSuccess && !changed ? t.saved : ""}
        </p>
      </div>
    </form>
  );
}

/** Members and guests: the same details, read-only (the reference person by name only). */
function DetailsList({ household }: { household: HouseholdDetails }) {
  const rows: [string, string][] = [
    [t.nameLabel, household.name ?? ""],
    [t.timeZoneLabel, (household.timeZone ?? "").replaceAll("_", " ")],
    [t.currencyLabel, household.homeCurrency ?? ""],
    [
      t.countryLabel,
      t.countries[(household.country ?? "US") as Country] ??
        household.country ??
        "",
    ],
    [
      t.referenceLabel,
      household.people?.find((p) => p.id === referenceOf(household))
        ?.displayName ?? "",
    ],
  ];
  return (
    <dl className="divide-y divide-line">
      {rows.map(([label, value]) => (
        <div
          key={label}
          className="flex justify-between gap-4 px-4 py-3 text-[15px]"
        >
          <dt className="text-ink/70">{label}</dt>
          <dd className="text-right">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

function RemoveDialog({
  person,
  onClose,
}: {
  person: Person;
  onClose: () => void;
}) {
  const remove = useRemovePerson();
  const name = person.displayName ?? "";
  return (
    <Modal title={t.removeTitle(name)} onClose={onClose}>
      <div className="flex flex-col gap-4">
        <p className="text-[15px]">{t.removeBody(name)}</p>
        {remove.isError && (
          <FormError message={detailedMessageFor(remove.error)} />
        )}
        <div className="flex flex-col gap-2">
          <button
            type="button"
            className={`${dangerButton} w-full`}
            data-autofocus
            disabled={remove.isPending}
            onClick={() =>
              person.id && remove.mutate(person.id, { onSuccess: onClose })
            }
          >
            {t.removeConfirm}
          </button>
          <button
            type="button"
            className={`${secondaryButton} w-full`}
            onClick={onClose}
          >
            {t.cancel}
          </button>
        </div>
      </div>
    </Modal>
  );
}

/**
 * Making someone a guest moves their private accounts to a new household of their own (the server
 * does it only when they have any), so it asks first.
 */
function GuestDialog({
  person,
  onClose,
}: {
  person: Person;
  onClose: () => void;
}) {
  const changeRole = useChangeRole();
  const name = person.displayName ?? "";
  return (
    <Modal title={t.guestTitle(name)} onClose={onClose}>
      <div className="flex flex-col gap-4">
        <p className="text-[15px]">{t.guestBody(name)}</p>
        {changeRole.isError && (
          <FormError message={detailedMessageFor(changeRole.error)} />
        )}
        <div className="flex flex-col gap-2">
          <button
            type="button"
            className={`${primaryButton} w-full`}
            data-autofocus
            disabled={changeRole.isPending}
            onClick={() =>
              person.id &&
              changeRole.mutate(
                { id: person.id, role: "guest" },
                { onSuccess: onClose },
              )
            }
          >
            {t.guestConfirm}
          </button>
          <button
            type="button"
            className={`${secondaryButton} w-full`}
            onClick={onClose}
          >
            {t.cancel}
          </button>
        </div>
      </div>
    </Modal>
  );
}

/** "male" → "Male" from a label map, or the value itself if the map doesn't know it. */
function labelFor(labels: Record<string, string>, value: string) {
  return labels[value] ?? value;
}

/**
 * Another person's avatar and name. Hovering, focusing, or tapping it opens a small card with their
 * About you (only the fields they filled in); Escape, moving away, or focus leaving closes it.
 */
function PersonWithAbout({
  person,
  timeZone,
  currency,
}: {
  person: Person;
  timeZone: string | undefined;
  currency: string;
}) {
  const card = t.aboutCard;
  const [open, setOpen] = useState(false);
  const cardId = useId();
  const name = person.displayName ?? "";

  useEffect(() => {
    if (!open) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") setOpen(false);
    };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [open]);

  const about = person.about;
  const rows: [string, string][] = [];
  if (about?.birthYear != null) {
    // Age in the household's time zone, from the birth year alone.
    const age = yearIn(timeZone) - about.birthYear;
    rows.push([card.age, new Intl.NumberFormat().format(age)]);
  }
  if (about?.sex) {
    rows.push([card.sex, labelFor(text.profile.sexes, about.sex)]);
  }
  if (about?.livingSituation) {
    rows.push([
      card.living,
      labelFor(text.profile.livingSituations, about.livingSituation),
    ]);
  }
  if (about?.grossIncomeYearly != null) {
    rows.push([card.income, formatMoney(about.grossIncomeYearly, currency)]);
  }

  return (
    <div
      className="relative min-w-0"
      onMouseEnter={() => setOpen(true)}
      onMouseLeave={() => setOpen(false)}
    >
      <button
        type="button"
        className="flex min-w-0 items-center gap-3 rounded-lg text-left focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        aria-describedby={open ? cardId : undefined}
        onFocus={() => setOpen(true)}
        onBlur={() => setOpen(false)}
        // A tap on a phone, where there's no hover.
        onClick={() => setOpen(true)}
      >
        <Avatar name={name} photoUrl={personPhotoUrl(person)} />
        <span className="truncate text-[15px] font-medium">{name}</span>
      </button>
      {open && (
        <div
          role="tooltip"
          id={cardId}
          className="absolute top-full left-0 z-20 mt-2 w-64 rounded-xl border border-line bg-card p-3 text-sm shadow-lg"
        >
          {rows.length === 0 ? (
            <p className="text-ink/70">{card.empty}</p>
          ) : (
            <dl className="grid grid-cols-[auto_1fr] gap-x-3 gap-y-1">
              {rows.map(([label, value]) => (
                <div key={label} className="contents">
                  <dt className="text-ink/70">{label}</dt>
                  <dd className="font-medium">{value}</dd>
                </div>
              ))}
            </dl>
          )}
        </div>
      )}
    </div>
  );
}

function PersonRow({
  person,
  isAdmin,
  timeZone,
  currency,
}: {
  person: Person;
  isAdmin: boolean;
  timeZone: string | undefined;
  currency: string;
}) {
  const changeRole = useChangeRole();
  const [removing, setRemoving] = useState(false);
  const [makingGuest, setMakingGuest] = useState(false);
  const name = person.displayName ?? "";
  const role = person.role ?? "member";
  // Your own role and membership change through Leave, so the last-admin rule reads clearly.
  const editable = isAdmin && !person.you;
  return (
    <li className="flex flex-wrap items-center gap-3 px-4 py-3">
      <div className="flex min-w-0 flex-1 items-center gap-3">
        {person.you ? (
          // Your own About you is in Settings → Profile, so your row has no card.
          <>
            <Avatar name={name} photoUrl={personPhotoUrl(person)} />
            <span className="truncate text-[15px] font-medium">{name}</span>
          </>
        ) : (
          <PersonWithAbout
            person={person}
            timeZone={timeZone}
            currency={currency}
          />
        )}
        {person.you && (
          <span className={`${badge} border-accent text-accent`}>{t.you}</span>
        )}
      </div>
      {editable ? (
        <>
          <select
            aria-label={t.roleFor(name)}
            className={`${inputClass} h-9 w-auto`}
            value={role}
            disabled={changeRole.isPending}
            onChange={(e) => {
              const next = e.target.value as Role;
              if (next === "guest") {
                setMakingGuest(true);
              } else if (person.id) {
                changeRole.mutate({ id: person.id, role: next });
              }
            }}
          >
            {roles.map((r) => (
              <option key={r} value={r}>
                {text.roles[r]}
              </option>
            ))}
          </select>
          <button
            type="button"
            className={smallButton}
            aria-label={t.removeLabel(name)}
            onClick={() => setRemoving(true)}
          >
            {t.remove}
          </button>
        </>
      ) : (
        <span className={`${badge} border-line text-ink/70`}>
          {text.roles[role]}
        </span>
      )}
      {changeRole.isError && (
        <div className="basis-full">
          <FormError message={detailedMessageFor(changeRole.error)} />
        </div>
      )}
      {removing && (
        <RemoveDialog person={person} onClose={() => setRemoving(false)} />
      )}
      {makingGuest && (
        <GuestDialog person={person} onClose={() => setMakingGuest(false)} />
      )}
    </li>
  );
}

/**
 * Copies a link that's still on its way. Safari allows a clipboard write only during the click, so
 * where the browser supports it the write starts at once and fills in when the link arrives.
 */
async function copyWhenReady(link: Promise<string>) {
  if (typeof ClipboardItem !== "undefined" && navigator.clipboard?.write) {
    await navigator.clipboard.write([
      new ClipboardItem({
        "text/plain": link.then(
          (url) => new Blob([url], { type: "text/plain" }),
        ),
      }),
    ]);
  } else {
    await navigator.clipboard.writeText(await link);
  }
}

const dateFormat = new Intl.DateTimeFormat(undefined, {
  dateStyle: "medium",
  timeStyle: "short",
});

type CopyState =
  { state: "idle" } | { state: "copied" } | { state: "failed"; url: string };

/**
 * A pending invite in the people list. Links are stored only as a hash, so "Copy link" makes a new
 * one (the old link stops working) and copies it; if the browser won't copy, the link is shown.
 */
function InviteRow({
  invite,
  hintId,
  revoking,
  onRevoke,
}: {
  invite: PendingInvite;
  /** The visible "the old link stops working" line under the list, which describes Copy link. */
  hintId: string;
  revoking: boolean;
  onRevoke: (id: string) => void;
}) {
  const fresh = useFreshInviteLink();
  const [copy, setCopy] = useState<CopyState>({ state: "idle" });
  const role = invite.role ?? "member";
  const label = invite.name || t.invitedAs[role];
  const expires = invite.expiresAt
    ? t.expires(dateFormat.format(new Date(invite.expiresAt)))
    : "";

  // "Copied" clears after a while, so copying again is announced again.
  useEffect(() => {
    if (copy.state !== "copied") return;
    const timer = setTimeout(() => setCopy({ state: "idle" }), 5000);
    return () => clearTimeout(timer);
  }, [copy]);

  const copyLink = async () => {
    if (!invite.id) return;
    setCopy({ state: "idle" });
    const link = fresh.mutateAsync(invite.id).then((r) => r.url ?? "");
    try {
      await copyWhenReady(link);
      setCopy({ state: "copied" });
    } catch {
      // A failed request shows its own error; a link that arrived but didn't copy is shown here.
      const url = await link.catch(() => null);
      if (url) setCopy({ state: "failed", url });
    }
  };

  return (
    <li className="flex flex-wrap items-center gap-3 px-4 py-3">
      <div className="flex min-w-0 flex-1 items-center gap-3">
        <Avatar />
        <div className="min-w-0">
          <div className="flex min-w-0 items-center gap-2">
            <span className="truncate text-[15px] font-medium">{label}</span>
            <span className={`${badge} border-warn text-warn`}>
              {t.pending}
            </span>
          </div>
          <p className="text-[13px] text-ink/70">
            {/* An unnamed invite's label already says the role. */}
            {invite.name ? t.inviteDetail(text.roles[role], expires) : expires}
          </p>
        </div>
      </div>
      <div className="flex items-center gap-2">
        <button
          type="button"
          className={smallButton}
          aria-label={t.copyLinkLabel(label)}
          aria-describedby={hintId}
          disabled={fresh.isPending}
          onClick={() => void copyLink()}
        >
          {t.copyLink}
        </button>
        <button
          type="button"
          className={smallButton}
          aria-label={t.revokeLabel(label)}
          disabled={revoking}
          onClick={() => invite.id && onRevoke(invite.id)}
        >
          {t.revoke}
        </button>
      </div>
      {/* Always in the page, even empty, so screen readers announce what goes in it. */}
      <output aria-live="polite" className="sr-only">
        {copy.state === "copied" && t.copiedOldStops}
        {copy.state === "failed" && t.copyFailedShowLink}
      </output>
      {copy.state === "copied" && (
        <p aria-hidden="true" className="basis-full text-[13px] text-ink/70">
          {t.copiedOldStops}
        </p>
      )}
      {copy.state === "failed" && (
        <div className="basis-full">
          <Field label={t.newLinkLabel(label)} hint={t.copyFailedShowLink}>
            {(props) => (
              <input
                {...props}
                readOnly
                value={copy.url}
                onFocus={(e) => e.target.select()}
                className={`${inputClass} font-mono text-[13px]`}
              />
            )}
          </Field>
        </div>
      )}
      {fresh.isError && (
        <div className="basis-full">
          <FormError message={messageFor(fresh.error)} />
        </div>
      )}
    </li>
  );
}

/**
 * Everyone in the household, then (admins only) the invites still waiting, in one list under
 * "<household> · <N people>". Admins invite from the header.
 */
function PeopleSection({
  household,
  isAdmin,
}: {
  household: HouseholdDetails;
  isAdmin: boolean;
}) {
  const invites = useInvites(isAdmin);
  const revoke = useRevokeInvite();
  const [inviting, setInviting] = useState(false);
  const inviteButton = useRef<HTMLButtonElement>(null);
  const hintId = useId();
  const people = household.people ?? [];
  const pending = isAdmin ? (invites.data ?? []) : [];
  // The revoked row disappears, so focus moves to the invite button instead of the page body.
  const onRevoke = (id: string) =>
    revoke.mutate(id, { onSuccess: () => inviteButton.current?.focus() });
  return (
    <Section
      title={t.peopleHeading(household.name ?? "", people.length)}
      action={
        isAdmin && (
          <button
            ref={inviteButton}
            type="button"
            className={accentButton}
            onClick={() => setInviting(true)}
          >
            <Plus className="size-4" aria-hidden />
            {text.inviteDialog.open}
          </button>
        )
      }
    >
      <ul className="divide-y divide-line">
        {people.map((person) => (
          <PersonRow
            key={person.id}
            person={person}
            isAdmin={isAdmin}
            timeZone={household.timeZone}
            currency={household.homeCurrency ?? "USD"}
          />
        ))}
        {pending.map((invite) => (
          <InviteRow
            key={invite.id}
            invite={invite}
            hintId={hintId}
            revoking={revoke.isPending}
            onRevoke={onRevoke}
          />
        ))}
      </ul>
      {pending.length > 0 && (
        <p
          id={hintId}
          className="border-t border-line px-4 py-3 text-[13px] text-ink/70"
        >
          {t.copyLinkHint}
        </p>
      )}
      {revoke.isError && (
        <div className="border-t border-line p-4">
          <FormError message={messageFor(revoke.error)} />
        </div>
      )}
      {isAdmin && invites.isError && (
        <div className="border-t border-line p-4">
          <FormError message={messageFor(invites.error)} />
        </div>
      )}
      {inviting && <InviteDialog onClose={() => setInviting(false)} />}
    </Section>
  );
}

/** The households you're in, with your role in each; switch to another or start a new one. */
function HouseholdsSection() {
  const me = useMe();
  const switchHousehold = useSwitchHousehold();
  const [creating, setCreating] = useState(false);
  const currentId = me.data?.household?.id;
  return (
    <Section
      title={t.householdsHeading}
      action={
        // Anyone signed in can start another household, guests included.
        <button
          type="button"
          className={accentButton}
          onClick={() => setCreating(true)}
        >
          <Plus className="size-4" aria-hidden />
          {text.switcher.newHousehold}
        </button>
      }
    >
      <ul className="divide-y divide-line">
        {(me.data?.households ?? []).map((h) => {
          const name = h.name ?? "";
          return (
            <li key={h.id} className="flex items-center gap-3 px-4 py-3">
              <div className="min-w-0 flex-1">
                <p className="truncate text-[15px] font-medium">{name}</p>
                <p className="text-[13px] text-ink/70">
                  {text.roles[h.role ?? "member"]}
                </p>
              </div>
              {h.id === currentId ? (
                <span className={`${badge} border-accent text-accent`}>
                  {t.current}
                </span>
              ) : (
                <button
                  type="button"
                  className={smallButton}
                  aria-label={t.switchLabel(name)}
                  disabled={switchHousehold.isPending}
                  onClick={() => h.id && switchHousehold.mutate(h.id)}
                >
                  {t.switch}
                </button>
              )}
            </li>
          );
        })}
      </ul>
      {switchHousehold.isError && (
        <div className="border-t border-line p-4">
          <FormError message={text.switcher.switchFailed} />
        </div>
      )}
      {creating && <NewHouseholdDialog onClose={() => setCreating(false)} />}
    </Section>
  );
}

/**
 * Settings, Household: the current household. Admins edit its name and time zone, change roles,
 * remove people, and manage invites in the people list; members and guests see it all read-only.
 * Below: the households you're in, then the danger zone, where anyone can leave, except the only
 * member, who deletes the household instead.
 */
export function HouseholdSettingsPage() {
  const me = useMe();
  const household = useHousehold();
  const [leaving, setLeaving] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const isAdmin = me.data?.role === "admin";
  const people = household.data?.people ?? [];
  const alone = people.length === 1;
  const name = household.data?.name ?? "";

  return (
    <div>
      <PageTitle>{t.title}</PageTitle>
      <PageSubtitle>{t.subtitle}</PageSubtitle>
      <div className="mt-6 flex max-w-2xl flex-col gap-4">
        {household.isPending && (
          <p className="text-sm text-ink/70">{t.loading}</p>
        )}
        {household.isError && (
          <FormError message={messageFor(household.error)} />
        )}
        {household.isSuccess && (
          <>
            <Section title={t.detailsHeading}>
              {isAdmin ? (
                <DetailsForm
                  key={household.data.id}
                  household={household.data}
                />
              ) : (
                <DetailsList household={household.data} />
              )}
            </Section>
            <PeopleSection household={household.data} isAdmin={isAdmin} />
          </>
        )}
        <HouseholdsSection />
        {household.isSuccess && (
          <Section title={t.dangerHeading}>
            {alone && isAdmin ? (
              <div className="flex flex-col items-start gap-3 p-4">
                <p className="text-[15px] text-ink/70">
                  {text.deleteHousehold.explain}
                </p>
                <button
                  type="button"
                  className={dangerButton}
                  onClick={() => setDeleting(true)}
                >
                  {text.deleteHousehold.button}
                </button>
              </div>
            ) : (
              <div className="flex flex-col items-start gap-3 p-4">
                <p className="text-[15px] text-ink/70">{text.leave.body}</p>
                <button
                  type="button"
                  className={secondaryButton}
                  onClick={() => setLeaving(true)}
                >
                  {text.leave.button}
                </button>
              </div>
            )}
          </Section>
        )}
      </div>
      {leaving && (
        <LeaveDialog householdName={name} onClose={() => setLeaving(false)} />
      )}
      {deleting && (
        <DeleteHouseholdDialog
          householdName={name}
          onClose={() => setDeleting(false)}
        />
      )}
    </div>
  );
}
