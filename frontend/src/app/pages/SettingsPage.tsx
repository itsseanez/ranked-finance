import { Link } from "react-router";
import { text } from "@/app/pages/text";

/** Settings. For now a placeholder that points to the Accounts page. */
export function SettingsPage() {
  return (
    <div className="mx-auto max-w-[1160px]">
      <h1 className="text-[28px] leading-tight font-bold min-[900px]:font-semibold">
        {text.settings.title}
      </h1>
      <p className="mt-2 text-[15px] text-ink/70">{text.settings.comingSoon}</p>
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
