import { useQueryClient } from "@tanstack/react-query";
import { Printer } from "lucide-react";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { Link, useBlocker } from "react-router";
import { smallButton, toolbarButton } from "@/components/styles";
import {
  savedReportQuery,
  useCreateSavedReport,
  useDeleteSavedReport,
  useSavedReports,
  useUpdateSavedReport,
  type SavedDetail,
} from "@/features/reports/api";
import type { ReportCards } from "@/features/reports/cards";
import { isCurrentPeriod } from "@/features/reports/period";
import { SaveReportDialog } from "@/features/reports/SaveReportDialog";
import {
  DeleteReportDialog,
  LeaveDialog,
} from "@/features/reports/SavedReportDialogs";
import {
  SavedReportsMenu,
  type SavedMenuChoice,
} from "@/features/reports/SavedReportsMenu";
import {
  fromSetup,
  isDirty,
  toSetup,
  type ReportState,
} from "@/features/reports/saved";
import { text } from "@/features/reports/text";
import { parseReportId } from "@/features/reports/url-state";
import { useCanEdit } from "@/lib/can-edit";
import { messageFor } from "@/lib/errors";

const reportOf = (search: string) => parseReportId(new URLSearchParams(search));

type Dialog = "save" | "rename" | "delete" | null;

/**
 * The page header, one line: the title, then at the right Saved reports ▾, the Recaps link, the
 * page's controls (Filters ▾), Save, and Print; they wrap under the title at narrow widths. Under
 * it, the open saved report's name and "Unsaved changes" (with Update and Save as new). It also asks
 * "Leave without saving?" before switching reports or leaving the page with changes, and lets the
 * browser ask before closing.
 */
export function SavedReportsHeader({
  title,
  controls,
  openId,
  detail,
  current: shown,
  yourCards,
  scopeOverridden = false,
  today,
  onOpen,
  onSaved,
}: {
  title: ReactNode;
  /** Controls before Save at the right of the line (Filters ▾). */
  controls?: ReactNode;
  openId: string | null;
  /** The open report as stored (reconciled), once loaded. */
  detail: SavedDetail | undefined;
  /** What the page shows now: the URL's period and filters, and the sections and cards in memory. */
  current: ReportState;
  /** Your own card layouts, which a report without cards opens to. */
  yourCards: ReportCards;
  /**
   * The page forces Just me (a household of one person). Saved reports are shared, so that never
   * reaches one: it isn't compared, Update keeps the stored scope, and a new report stores Household.
   */
  scopeOverridden?: boolean;
  today?: string;
  /** Show a report from the menu (null is your layout). */
  onOpen: (report: SavedDetail | null) => void;
  /**
   * A new report was saved from what the page shows; it opens as stored, so a period saved as
   * relative opens to the current one.
   */
  onSaved: (report: SavedDetail) => void;
}) {
  const t = text.saved;
  const client = useQueryClient();
  // A guest opens saved reports but can't save, update, rename, or delete them.
  const canEdit = useCanEdit();
  const list = useSavedReports();
  const create = useCreateSavedReport();
  const update = useUpdateSavedReport();
  // Its own mutation, so a refused name never reads as a failed Update.
  const rename = useUpdateSavedReport();
  const remove = useDeleteSavedReport();
  const [dialog, setDialog] = useState<Dialog>(null);
  const [openError, setOpenError] = useState<string | null>(null);
  /** A switch waiting on "Leave without saving?". */
  const [pendingOpen, setPendingOpen] = useState<{ id: string | null } | null>(
    null,
  );

  const name = openId && detail?.id === openId ? (detail.name ?? "") : null;
  const stored = name !== null ? detail?.setup : undefined;
  const current: ReportState = scopeOverridden
    ? { ...shown, scope: stored ? fromSetup(stored).scope : "household" }
    : shown;
  // A guest can't keep changes, so there is nothing unsaved to warn about.
  const dirty =
    canEdit &&
    stored !== undefined &&
    isDirty(current, stored, today, yourCards);

  /**
   * The report this header is about to show itself (after its own prompt, or a new save), so the
   * blocker lets that one switch through. Undefined when no switch is under way.
   */
  const opening = useRef<string | null | undefined>(undefined);
  useEffect(() => {
    opening.current = undefined;
  }, [openId]);
  const show = (report: SavedDetail | null) => {
    opening.current = report?.id ?? null;
    onOpen(report);
  };

  // Leaving the page, or closing the report (the rail's Reports link drops `?report`), asks first.
  // Changes within the report (a period step, a filter) keep the same report and never ask.
  const blocker = useBlocker(({ currentLocation, nextLocation }) => {
    if (!dirty) return false;
    if (currentLocation.pathname !== nextLocation.pathname) return true;
    const next = reportOf(nextLocation.search);
    if (next === reportOf(currentLocation.search)) return false;
    return next !== opening.current;
  });

  // Closing or reloading the tab gets the browser's own prompt, only while there are changes.
  useEffect(() => {
    if (!dirty) return;
    const onBeforeUnload = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      // Older browsers show the prompt only when returnValue is set.
      event.returnValue = "";
    };
    window.addEventListener("beforeunload", onBeforeUnload);
    return () => window.removeEventListener("beforeunload", onBeforeUnload);
  }, [dirty]);

  const open = async (id: string | null) => {
    setOpenError(null);
    if (id === null) return show(null);
    try {
      show(await client.fetchQuery(savedReportQuery(id)));
    } catch (error) {
      setOpenError(`${t.loadFailed} ${messageFor(error)}`);
    }
  };

  /** Update keeps a relative period relative while the page shows the current one. */
  const updateOpen = (then?: () => void) => {
    if (!openId) return;
    const relative =
      stored?.period?.kind !== "fixed" &&
      isCurrentPeriod(current.period, today);
    update.mutate(
      { id: openId, setup: toSetup(current, { today, relative }) },
      { onSuccess: () => then?.() },
    );
  };

  const choose = (choice: SavedMenuChoice) => {
    if (choice.kind === "rename" || choice.kind === "delete") {
      rename.reset();
      remove.reset();
      setDialog(choice.kind);
    } else if (dirty) {
      update.reset();
      setPendingOpen({ id: choice.id });
    } else void open(choice.id);
  };

  const leaving = blocker.state === "blocked" || pendingOpen !== null;
  const leave = () => {
    if (blocker.state === "blocked") blocker.proceed();
    if (pendingOpen) void open(pendingOpen.id);
    setPendingOpen(null);
  };
  const stay = () => {
    if (blocker.state === "blocked") blocker.reset();
    setPendingOpen(null);
  };

  return (
    <div className="flex flex-col gap-2 print:hidden">
      {/* The title on the left; every action in one group on the right, all one height. At phone
          width the group wraps under the title, left-aligned. */}
      <div className="flex flex-wrap items-center gap-x-6 gap-y-3">
        <div className="min-w-0 basis-full sm:basis-auto">{title}</div>
        <div className="flex flex-wrap items-center gap-2 sm:ml-auto sm:justify-end">
          <SavedReportsMenu
            reports={list.data ?? []}
            openId={openId}
            canEdit={canEdit}
            onChoose={choose}
          />
          <Link to="/reports/recaps" className={toolbarButton}>
            {text.recaps.title}
          </Link>
          {controls}
          {canEdit && (
            <button
              type="button"
              className={toolbarButton}
              onClick={() => {
                create.reset();
                setDialog("save");
              }}
            >
              {t.save}
            </button>
          )}
          <button
            type="button"
            onClick={() => window.print()}
            className={toolbarButton}
          >
            <Printer className="size-4" aria-hidden />
            {/* Icon only at phone width, so the actions fit on one row; still named. */}
            <span className="sr-only sm:not-sr-only">{text.print.button}</span>
          </button>
        </div>
      </div>
      <div className="empty:hidden">
        {name !== null && (
          <div className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1">
            <p className="text-[15px] font-medium">{name}</p>
            {dirty && (
              <>
                <p className="text-sm text-warn">{t.unsaved}</p>
                <button
                  type="button"
                  className={smallButton}
                  disabled={update.isPending}
                  onClick={() => updateOpen()}
                >
                  {t.update}
                </button>
                <button
                  type="button"
                  className={smallButton}
                  onClick={() => {
                    create.reset();
                    setDialog("save");
                  }}
                >
                  {t.saveAsNew}
                </button>
              </>
            )}
          </div>
        )}
        {name !== null && (detail?.droppedFilters ?? 0) > 0 && (
          <p className="mt-1 text-sm text-ink/70">
            {t.dropped(detail?.droppedFilters ?? 0)}
          </p>
        )}
        {update.isError && dialog === null && !leaving && (
          <p role="alert" className="mt-1 text-sm text-warn">
            {t.updateFailed} {messageFor(update.error)}
          </p>
        )}
        {openError && (
          <p role="alert" className="mt-1 text-sm text-warn">
            {openError}
          </p>
        )}
      </div>
      {dialog === "save" && (
        <SaveReportDialog
          mode="save"
          period={current.period}
          today={today}
          pending={create.isPending}
          error={create.error}
          onClose={() => setDialog(null)}
          onSave={(newName, relative) => {
            const setup = toSetup(
              scopeOverridden ? { ...current, scope: "household" } : current,
              { today, relative },
            );
            create.mutate(
              { name: newName, setup },
              {
                onSuccess: (summary) => {
                  setDialog(null);
                  if (!summary.id) return;
                  opening.current = summary.id;
                  onSaved({ ...summary, setup });
                },
              },
            );
          }}
        />
      )}
      {dialog === "rename" && openId && name !== null && (
        <SaveReportDialog
          mode="rename"
          initialName={name}
          pending={rename.isPending}
          error={rename.error}
          onClose={() => setDialog(null)}
          onSave={(newName) =>
            rename.mutate(
              { id: openId, name: newName },
              { onSuccess: () => setDialog(null) },
            )
          }
        />
      )}
      {dialog === "delete" && openId && name !== null && (
        <DeleteReportDialog
          name={name}
          pending={remove.isPending}
          error={remove.isError ? messageFor(remove.error) : null}
          onClose={() => setDialog(null)}
          onConfirm={() =>
            remove.mutate(openId, {
              onSuccess: () => {
                setDialog(null);
                show(null);
              },
            })
          }
        />
      )}
      {leaving && (
        <LeaveDialog
          name={name ?? ""}
          pending={update.isPending}
          error={update.isError ? messageFor(update.error) : null}
          onClose={stay}
          onLeave={leave}
          onSave={() => updateOpen(leave)}
        />
      )}
    </div>
  );
}
