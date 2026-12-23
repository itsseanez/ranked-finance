import { Plus } from "lucide-react";
import { useId, useState, type FormEvent, type ReactNode } from "react";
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
  useRevokeInvite,
  useUpdateHousehold,
  type HouseholdDetails,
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

/** Admins: the name and time zone, editable; the home currency is fixed at creation. */
function DetailsForm({ household }: { household: HouseholdDetails }) {
  const update = useUpdateHousehold();
  const [name, setName] = useState(household.name ?? "");
  const [timeZone, setTimeZone] = useState(household.timeZone ?? "");
  const errors = fieldErrors(update.error);
  const changed =
    name.trim() !== (household.name ?? "") ||
    timeZone !== (household.timeZone ?? "");

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    update.mutate({
      name: name.trim() !== household.name ? name.trim() : undefined,
      timeZone: timeZone !== household.timeZone ? timeZone : undefined,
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

/** Members and guests: the same details, read-only. */
function DetailsList({ household }: { household: HouseholdDetails }) {
  const rows: [string, string][] = [
    [t.nameLabel, household.name ?? ""],
    [t.timeZoneLabel, (household.timeZone ?? "").replaceAll("_", " ")],
    [t.currencyLabel, household.homeCurrency ?? ""],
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

function PersonRow({ person, isAdmin }: { person: Person; isAdmin: boolean }) {
  const changeRole = useChangeRole();
  const [removing, setRemoving] = useState(false);
  const [makingGuest, setMakingGuest] = useState(false);
  const name = person.displayName ?? "";
  const role = person.role ?? "member";
  // Your own role and membership change through Leave, so the last-admin rule reads clearly.
  const editable = isAdmin && !person.you;
  return (
    <li className="flex flex-wrap items-center gap-3 px-4 py-3">
      <div className="flex min-w-0 flex-1 items-center gap-2">
        <span className="truncate text-[15px] font-medium">{name}</span>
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

function PendingInvites() {
  const invites = useInvites(true);
  const revoke = useRevokeInvite();
  const [inviting, setInviting] = useState(false);
  const formatDate = new Intl.DateTimeFormat(undefined, {
    dateStyle: "medium",
    timeStyle: "short",
  });
  return (
    <Section
      title={t.invitesHeading}
      action={
        <button
          type="button"
          className={accentButton}
          onClick={() => setInviting(true)}
        >
          <Plus className="size-4" aria-hidden />
          {text.inviteDialog.open}
        </button>
      }
    >
      {invites.isError && (
        <div className="p-4">
          <FormError message={messageFor(invites.error)} />
        </div>
      )}
      {invites.isSuccess && invites.data.length === 0 && (
        <p className="px-4 py-3 text-[15px] text-ink/70">{t.noInvites}</p>
      )}
      {invites.isSuccess && invites.data.length > 0 && (
        <ul className="divide-y divide-line">
          {invites.data.map((invite) => {
            const label = t.inviteFor(
              invite.name,
              text.roles[invite.role ?? "member"],
            );
            return (
              <li key={invite.id} className="flex items-center gap-3 px-4 py-3">
                <div className="min-w-0 flex-1">
                  <p className="truncate text-[15px]">{label}</p>
                  {invite.expiresAt && (
                    <p className="text-[13px] text-ink/70">
                      {t.expires(formatDate.format(new Date(invite.expiresAt)))}
                    </p>
                  )}
                </div>
                <button
                  type="button"
                  className={smallButton}
                  aria-label={t.revokeLabel(label)}
                  disabled={revoke.isPending}
                  onClick={() => invite.id && revoke.mutate(invite.id)}
                >
                  {t.revoke}
                </button>
              </li>
            );
          })}
        </ul>
      )}
      {revoke.isError && (
        <div className="p-4">
          <FormError message={messageFor(revoke.error)} />
        </div>
      )}
      {inviting && <InviteDialog onClose={() => setInviting(false)} />}
    </Section>
  );
}

/**
 * Settings, Household: the current household. Admins edit its name and time zone, change roles,
 * remove people, and manage invites; members and guests see the details and people read-only.
 * Anyone can leave, except the only member, who deletes the household instead.
 */
export function HouseholdSettingsPage() {
  const me = useMe();
  const household = useHousehold();
  const [leaving, setLeaving] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [creating, setCreating] = useState(false);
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
            <Section title={t.peopleHeading}>
              <ul className="divide-y divide-line">
                {people.map((person) => (
                  <PersonRow
                    key={person.id}
                    person={person}
                    isAdmin={isAdmin}
                  />
                ))}
              </ul>
            </Section>
            {isAdmin && <PendingInvites />}
            {alone && isAdmin ? (
              <Section title={text.deleteHousehold.heading}>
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
              </Section>
            ) : (
              <div>
                <button
                  type="button"
                  className={secondaryButton}
                  onClick={() => setLeaving(true)}
                >
                  {text.leave.button}
                </button>
              </div>
            )}
          </>
        )}
        {/* Anyone signed in can start another household, guests included. */}
        <div>
          <button
            type="button"
            className={secondaryButton}
            onClick={() => setCreating(true)}
          >
            {text.switcher.newHousehold}
          </button>
        </div>
      </div>
      {creating && <NewHouseholdDialog onClose={() => setCreating(false)} />}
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
