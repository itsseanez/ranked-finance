import {
  Banknote,
  House,
  Landmark,
  Tag,
  UserRound,
  Wallet,
  type LucideIcon,
} from "lucide-react";
import { text } from "@/app/pages/text";

export type SettingsSection = { to: string; label: string; icon: LucideIcon };
export type SettingsGroup = { heading: string; sections: SettingsSection[] };

/** Settings' sections, under section headings (the side panel lists them; the command bar's /go offers them). Only sections with content are listed. */
export const settingsGroups: SettingsGroup[] = [
  {
    heading: text.settings.general,
    sections: [
      { to: "/settings/accounts", label: text.settings.accounts, icon: Wallet },
      {
        to: "/settings/institutions",
        label: text.settings.institutions,
        icon: Landmark,
      },
      { to: "/settings/income", label: text.settings.income, icon: Banknote },
      { to: "/settings/tags", label: text.settings.tags, icon: Tag },
      {
        to: "/settings/household",
        label: text.settings.household,
        icon: House,
      },
    ],
  },
  {
    heading: text.settings.you,
    sections: [
      {
        to: "/settings/profile",
        label: text.settings.profile,
        icon: UserRound,
      },
    ],
  },
];
