import { Link } from "react-router";
import { text } from "@/app/pages/text";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";

/** Settings. For now a placeholder that points to the Accounts page. */
export function SettingsPage() {
  return (
    <div className="mx-auto max-w-[1160px]">
      <PageTitle>{text.settings.title}</PageTitle>
      <PageSubtitle>{text.settings.comingSoon}</PageSubtitle>
      <p className="mt-4 text-[15px]">
        {text.settings.accountsPrefix}
        <Link
          to="/accounts"
          className="rounded underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        >
          {text.settings.accountsLink}
        </Link>
        {text.settings.accountsSuffix}
      </p>
    </div>
  );
}
