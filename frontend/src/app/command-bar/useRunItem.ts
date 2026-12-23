import { useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "react-router";
import type { ResultItem } from "@/app/command-bar/useCommandResults";
import { useSwitchHousehold } from "@/features/households/api";
import { savedReportQuery } from "@/features/reports/api";
import { savedReportPath } from "@/features/reports/saved";
import { useAddAccount, useAddAsset } from "@/lib/add-account";
import { applyChoice, saveChoice, type ThemeChoice } from "@/lib/theme";

const reportsWith = (key: "merchantKey" | "categoryKey", value: string) =>
  `/reports?${new URLSearchParams({ [key]: value })}`;

/**
 * What Enter (or a click) does with a row. A command that expects a word isn't run: the bar
 * completes it instead (`complete`), so this only sees /review and /invite among commands.
 */
export function useRunItem({ onInvite }: { onInvite: () => void }) {
  const navigate = useNavigate();
  const client = useQueryClient();
  const switchHousehold = useSwitchHousehold();
  const openAddAccount = useAddAccount();
  const openAddAsset = useAddAsset();

  return (item: ResultItem) => {
    switch (item.kind) {
      case "page":
        return void navigate(item.id);
      case "account":
        return void navigate(`/accounts/${encodeURIComponent(item.id)}`);
      case "transaction":
        // openId: the row the account page lists (a split purchase's newest line, not the parent).
        return void navigate(
          `/accounts/${encodeURIComponent(item.hit?.accountId ?? "")}?${new URLSearchParams({ tx: item.hit?.openId ?? item.id })}`,
        );
      case "merchant":
        return void navigate(reportsWith("merchantKey", item.id));
      case "category":
        return void navigate(reportsWith("categoryKey", item.id));
      case "report":
        // Opened as the Saved reports menu opens it: its period, filters, and view. If it can't be
        // read (deleted meanwhile), Reports opens it by id and says so.
        return void client
          .fetchQuery(savedReportQuery(item.id))
          .then(
            savedReportPath,
            () => `/reports?${new URLSearchParams({ report: item.id })}`,
          )
          .then((to) => navigate(to));
      case "household":
        return switchHousehold.mutate(item.id);
      case "theme":
        // Applied here, not through a hook's state: the phone's bar closes as soon as this runs.
        saveChoice(item.id as ThemeChoice);
        return applyChoice(item.id as ThemeChoice);
      case "addKind":
        if (item.id === "asset") return openAddAsset();
        // A bank starts on the way-to-add step (link a bank, or enter it by hand); an account on
        // the type list.
        if (item.id === "bank") return openAddAccount();
        return openAddAccount(undefined, { chooseType: "all" });
      case "command":
        if (item.id === "review") return void navigate("/money");
        if (item.id === "invite") return onInvite();
        return;
    }
  };
}
