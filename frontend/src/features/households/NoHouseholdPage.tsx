import { useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import { useNavigate } from "react-router";
import { FormError } from "@/components/Field";
import { primaryButton, secondaryButton } from "@/components/styles";
import { Wordmark } from "@/components/Wordmark";
import { signOut } from "@/features/households/api";
import { HouseholdNotice } from "@/features/households/HouseholdNotice";
import { NewHouseholdDialog } from "@/features/households/NewHouseholdDialog";
import { text } from "@/features/households/text";
import { messageFor } from "@/lib/errors";

/**
 * What a signed-in person with no household sees in place of the app (they left or were removed
 * from every household): create one, or open an invite link they were sent.
 */
export function NoHouseholdPage() {
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const t = text.noHousehold;

  const onSignOut = async () => {
    setError(null);
    try {
      await signOut();
      queryClient.clear();
      await navigate("/login", { replace: true });
    } catch (caught) {
      setError(caught);
    }
  };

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
          onClick={() => void onSignOut()}
        >
          {t.signOut}
        </button>
        {error != null && (
          <div className="mt-4">
            <FormError message={messageFor(error)} />
          </div>
        )}
      </div>
      {creating && <NewHouseholdDialog onClose={() => setCreating(false)} />}
    </main>
  );
}
