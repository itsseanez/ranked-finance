import { useState } from "react";
import { FormError } from "@/components/Field";
import { primaryButton, secondaryButton } from "@/components/styles";
import { Wordmark } from "@/components/Wordmark";
import { HouseholdNotice } from "@/features/households/HouseholdNotice";
import { NewHouseholdDialog } from "@/features/households/NewHouseholdDialog";
import { text } from "@/features/households/text";
import { messageFor } from "@/lib/errors";
import { useSignOut } from "@/lib/sign-out";

/**
 * What a signed-in person with no household sees in place of the app (they left or were removed
 * from every household): create one, or open an invite link they were sent.
 */
export function NoHouseholdPage() {
  const [creating, setCreating] = useState(false);
  const signOut = useSignOut();
  const t = text.noHousehold;

  return (
    <main className="flex min-h-screen items-center justify-center px-6">
      <div className="w-full max-w-sm">
        <p className="text-3xl">
          <Wordmark />
        </p>
        <div className="mt-6">
          <HouseholdNotice />
        </div>
        <h1 className="text-2xl font-semibold">{t.title}</h1>
        <p className="mt-2 text-ink/70">{t.body}</p>
        <button
          type="button"
          className={`${primaryButton} mt-6 w-full`}
          onClick={() => setCreating(true)}
        >
          {t.create}
        </button>
        <button
          type="button"
          className={`${secondaryButton} mt-3 w-full`}
          disabled={signOut.isPending}
          onClick={() => signOut.mutate()}
        >
          {t.signOut}
        </button>
        {signOut.isError && (
          <div className="mt-4">
            <FormError message={messageFor(signOut.error)} />
          </div>
        )}
      </div>
      {creating && <NewHouseholdDialog onClose={() => setCreating(false)} />}
    </main>
  );
}
