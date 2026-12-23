/* oxlint-disable jsx-a11y/prefer-tag-over-role -- the ARIA combobox pattern: <select> and <datalist> can't hold rows with several parts, groups, or a link row */
import { Search, X } from "lucide-react";
import { useEffect, useId, useRef, useState, type KeyboardEvent } from "react";
import { CommandRow } from "@/app/command-bar/CommandRow";
import { commands, type CommandContext } from "@/app/command-bar/commands";
import { complete, parse, type ParsedInput } from "@/app/command-bar/parse";
import { useBarShortcut } from "@/app/command-bar/shortcut";
import { barText } from "@/app/command-bar/text";
import {
  useCommandResults,
  type CommandResults,
  type ResultItem,
} from "@/app/command-bar/useCommandResults";
import { useRunItem } from "@/app/command-bar/useRunItem";
import { InviteDialog } from "@/features/households/InviteDialog";
import { useMe } from "@/lib/me";

/** Apple keyboards say ⌘K; everything else Ctrl K. */
const isMac = () =>
  typeof navigator !== "undefined" &&
  /Mac|iPhone|iPad|iPod/.test(navigator.platform || navigator.userAgent);

type Row = { item: ResultItem; group: number; reportsLink?: boolean };

/**
 * What the list says when it has no rows (or is still looking). With rows on screen, only the
 * purchase search's state is said (a status line, never an option).
 */
function messageFor(
  parsed: ParsedInput,
  results: CommandResults,
): string | null {
  if (results.failed) return barText.failed;
  if (parsed.kind === "commandPrefix") return barText.noCommands(parsed.prefix);
  if (parsed.kind === "text") {
    if (results.loading) return barText.loading;
    return barText.noMatches(parsed.text.trim());
  }
  if (parsed.kind !== "command") return null;
  const arg = parsed.arg.trim();
  if (parsed.command === "transactions") {
    if (arg.length < 2) return barText.typeMore;
    if (results.loading) return barText.loading;
    return barText.noPurchases(arg);
  }
  if (results.loading) return barText.loading;
  return barText.noMatches(arg);
}

/**
 * The search and command bar, in Claude Code's style: type to search pages, accounts, saved
 * reports, and purchases at once, or `/` for commands. `bar` sits in the desktop top bar with the
 * list dropping under it; `sheet` fills a phone's width (the phone top bar's search button opens
 * it, and `onClose` closes it).
 */
export function CommandBar({
  variant,
  onClose,
}: {
  variant: "bar" | "sheet";
  onClose?: () => void;
}) {
  const me = useMe().data;
  const ctx: CommandContext = {
    role: me?.role ?? null,
    householdCount: me?.households?.length ?? 0,
  };
  const sheet = variant === "sheet";
  const [input, setInput] = useState("");
  const [focused, setFocused] = useState(false);
  // Saved reports and the accounts list load the first time the bar is used, not on every page.
  const [used, setUsed] = useState(sheet);
  const [highlight, setHighlight] = useState(0);
  const [inviting, setInviting] = useState(false);
  const inputRef = useRef<HTMLInputElement>(null);
  const closeButton = useRef<HTMLButtonElement>(null);
  /** Where focus goes back to on Escape. */
  const returnTo = useRef<HTMLElement | null>(null);
  const listboxId = useId();
  const hintId = useId();

  // Only spaces count as nothing typed, for what is listed and for whether the list is open.
  const typed = input.trim() === "" ? "" : input;
  const parsed = parse(typed, ctx);
  const results = useCommandResults(parsed, ctx, used);
  const run = useRunItem({ onInvite: () => setInviting(true) });

  const rows: Row[] = results.groups.flatMap((g, group) =>
    g.items.map((item) => ({ item, group })),
  );
  if (results.reportsLink) {
    rows.push({
      item: {
        kind: "merchant",
        id: results.reportsLink.merchantKey,
        label: barText.reportsLink(results.reportsLink.merchantName),
      },
      group: results.groups.length,
      reportsLink: true,
    });
  }
  const current = rows.length > 0 ? Math.min(highlight, rows.length - 1) : -1;
  const highlighted = current >= 0 ? rows[current] : null;
  const optionId = (index: number) => `${listboxId}-${index}`;
  // Nothing opens until something is typed: `/` for the commands, other text for the search.
  const open = focused && typed !== "" && !inviting;
  const message =
    rows.length === 0
      ? messageFor(parsed, results)
      : results.purchases?.failed
        ? barText.purchasesFailed
        : results.purchases?.loading
          ? barText.purchasesLoading
          : null;

  // The expected word, faint after the command, until typing starts.
  const chosen =
    parsed.kind === "command" && parsed.arg === ""
      ? commands.find((c) => c.id === parsed.command)
      : undefined;
  const hint = chosen?.arg ?? null;

  const change = (next: string) => {
    setInput(next);
    setHighlight(0);
  };

  /** Escape: empty the bar, close it, and put focus back where it was. */
  const close = () => {
    change("");
    const target = returnTo.current;
    returnTo.current = null;
    if (target?.isConnected && target !== inputRef.current) target.focus();
    else inputRef.current?.blur();
    onClose?.();
  };

  const runRow = (row: Row) => {
    if (row.item.kind === "command") {
      const command = commands.find((c) => c.id === row.item.id);
      // A command that expects a word completes, so the word can be typed next.
      if (command?.arg) return change(`${command.name} `);
    }
    run(row.item);
    change("");
    // The invite dialog opens over the bar, and gives focus back to it when it closes.
    if (row.item.kind === "command" && row.item.id === "invite") return;
    returnTo.current = null;
    inputRef.current?.blur();
    onClose?.();
  };

  // The phone sheet opens with focus in the bar, remembering what had it.
  useEffect(() => {
    if (!sheet) return;
    if (document.activeElement instanceof HTMLElement)
      returnTo.current = document.activeElement;
    inputRef.current?.focus();
  }, [sheet]);

  useBarShortcut((slash) => {
    if (sheet) return;
    const active = document.activeElement;
    if (active instanceof HTMLElement && active !== inputRef.current)
      returnTo.current = active;
    if (slash && input === "") change("/");
    inputRef.current?.focus();
  });

  const onKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    switch (event.key) {
      case "ArrowDown":
      case "ArrowUp": {
        if (!open || rows.length === 0) return;
        event.preventDefault();
        const step = event.key === "ArrowDown" ? 1 : -1;
        setHighlight((current + step + rows.length) % rows.length);
        return;
      }
      case "Tab": {
        if (sheet && event.shiftKey) {
          // The sheet keeps focus: Shift+Tab goes round to its close button.
          event.preventDefault();
          closeButton.current?.focus();
          return;
        }
        if (!open || event.shiftKey) return;
        const suggestion =
          highlighted && !highlighted.reportsLink ? highlighted.item : null;
        const next = complete(input, suggestion, ctx);
        if (next === input) return;
        event.preventDefault();
        change(next);
        return;
      }
      case "Enter":
        // A closed list has nothing on screen to run.
        if (!open || !highlighted) return;
        event.preventDefault();
        runRow(highlighted);
        return;
      case "Escape":
        event.preventDefault();
        event.stopPropagation();
        close();
        return;
    }
  };

  const field = (
    <div className="relative flex min-w-0 flex-1 items-center">
      <Search
        aria-hidden
        className="pointer-events-none absolute left-3 size-4 text-ink/70"
      />
      <input
        ref={inputRef}
        type="text"
        role="combobox"
        aria-label={barText.label}
        aria-expanded={open}
        aria-controls={listboxId}
        aria-autocomplete="list"
        aria-activedescendant={
          open && current >= 0 ? optionId(current) : undefined
        }
        aria-describedby={hint ? hintId : undefined}
        autoComplete="off"
        spellCheck={false}
        placeholder={barText.placeholder}
        value={input}
        onChange={(event) => change(event.target.value)}
        onKeyDown={onKeyDown}
        onFocus={(event) => {
          setFocused(true);
          setUsed(true);
          if (!returnTo.current && event.relatedTarget instanceof HTMLElement)
            returnTo.current = event.relatedTarget;
        }}
        onBlur={() => setFocused(false)}
        className="h-10 w-full rounded-full border border-line bg-card pr-14 pl-9 text-sm placeholder:text-ink/70 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
      />
      {!focused && input === "" && (
        // Decorative: the shortcut that focuses the bar. The bar's name says what it is.
        <kbd
          aria-hidden="true"
          className="pointer-events-none absolute right-3 rounded border border-line bg-page px-1.5 py-0.5 font-mono text-xs text-ink/70"
        >
          {isMac() ? barText.shortcutMac : barText.shortcutOther}
        </kbd>
      )}
      {hint && (
        // The typed text, invisible, pushes the hint to just after the cursor.
        <span
          aria-hidden
          className="pointer-events-none absolute inset-y-0 left-[37px] flex items-center overflow-hidden pr-4 text-sm whitespace-pre"
        >
          <span className="invisible">{input}</span>
          <span id={hintId} data-testid="command-hint" className="text-ink/70">
            {hint}
          </span>
        </span>
      )}
    </div>
  );

  const list = open && (
    <div
      className={
        sheet
          ? "flex-1 overflow-y-auto overscroll-contain"
          : "absolute top-full right-0 z-30 mt-2 w-[min(36rem,calc(100vw-2rem))] overflow-hidden rounded-xl border border-line bg-card shadow-xl"
      }
    >
      <div
        id={listboxId}
        role="listbox"
        aria-label={barText.label}
        aria-busy={results.loading}
        className={`overflow-y-auto py-1 ${sheet ? "" : "max-h-[min(28rem,70vh)]"}`}
      >
        {results.groups.map((g, group) => (
          <div key={g.title} role="group" aria-label={g.title} className="py-1">
            {/* Plain text lists several kinds at once, so each gets its heading. */}
            {parsed.kind === "text" && (
              <div
                aria-hidden
                className="px-4 pt-1 pb-1 text-xs font-semibold tracking-wide text-ink/70 uppercase"
              >
                {g.title}
              </div>
            )}
            {rows.map((row, index) =>
              row.group === group && !row.reportsLink ? (
                <Option
                  key={optionId(index)}
                  id={optionId(index)}
                  row={row}
                  selected={index === current}
                  onHover={() => setHighlight(index)}
                  onRun={() => runRow(row)}
                />
              ) : null,
            )}
          </div>
        ))}
        {rows.map((row, index) =>
          row.reportsLink ? (
            <div
              key="reports-link"
              role="presentation"
              className="border-t border-line pt-1"
            >
              <Option
                id={optionId(index)}
                row={row}
                selected={index === current}
                onHover={() => setHighlight(index)}
                onRun={() => runRow(row)}
              />
            </div>
          ) : null,
        )}
      </div>
      {message && (
        <p role="status" className="px-4 py-3 text-sm text-ink/70">
          {message}
        </p>
      )}
      {!sheet && (
        <p className="border-t border-line px-4 py-2 font-mono text-xs text-ink/70">
          {barText.keyHints}
        </p>
      )}
    </div>
  );

  const invite = inviting && (
    <InviteDialog
      onClose={() => {
        setInviting(false);
        if (sheet) close();
      }}
    />
  );

  if (sheet) {
    return (
      <>
        {!inviting && (
          <div
            role="dialog"
            aria-modal="true"
            aria-label={barText.label}
            className="fixed inset-0 z-30 flex flex-col bg-card"
          >
            <div className="flex items-center gap-2 border-b border-line py-2 pr-[max(0.5rem,env(safe-area-inset-right))] pl-[max(0.75rem,env(safe-area-inset-left))]">
              {field}
              <button
                ref={closeButton}
                type="button"
                aria-label={barText.close}
                onClick={close}
                onKeyDown={(event) => {
                  // The sheet keeps focus: Tab goes back round to the bar, and Escape closes.
                  if (event.key === "Escape") close();
                  if (event.key === "Tab" && !event.shiftKey) {
                    event.preventDefault();
                    inputRef.current?.focus();
                  }
                }}
                className="grid size-10 shrink-0 place-items-center rounded-full hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
              >
                <X className="size-5" aria-hidden />
              </button>
            </div>
            {list}
          </div>
        )}
        {invite}
      </>
    );
  }

  return (
    <div className="relative w-[min(24rem,100%)]">
      {field}
      {list}
      {invite}
    </div>
  );
}

function Option({
  id,
  row,
  selected,
  onHover,
  onRun,
}: {
  id: string;
  row: Row;
  selected: boolean;
  onHover: () => void;
  onRun: () => void;
}) {
  return (
    // Options take no focus: the bar keeps it, and aria-activedescendant points here. A click runs
    // the row; the mouse-down is held so the bar doesn't lose focus first.
    // oxlint-disable-next-line jsx-a11y/click-events-have-key-events, jsx-a11y/interactive-supports-focus -- the bar keeps focus and handles the keys (Enter runs the highlighted row)
    <div
      id={id}
      role="option"
      aria-selected={selected}
      onMouseDown={(event) => event.preventDefault()}
      onMouseMove={onHover}
      onClick={onRun}
      className={`mx-1 flex cursor-pointer items-center gap-3 rounded-lg px-3 py-2 text-sm ${
        selected
          ? "bg-accent-tint outline-2 -outline-offset-2 outline-accent/40"
          : ""
      } ${row.reportsLink ? "font-medium text-accent" : ""}`}
    >
      <CommandRow item={row.item} />
    </div>
  );
}
