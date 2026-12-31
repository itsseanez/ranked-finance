import {
  useMutation,
  useQuery,
  useQueryClient,
  type QueryClient,
} from "@tanstack/react-query";
import { useCallback, useEffect, useRef, useState } from "react";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { cardLayoutsQueryKey } from "@/lib/query-keys";
import { DESKTOP_MEDIA_QUERY } from "@/lib/shell-layout";
import { useMediaQuery } from "@/lib/use-media-query";

/**
 * The customizable pages and their cards, in default order. The server has the same list
 * (`CardLayoutPages`) and refuses anything else; a test on each side pins it. Reports' Income tab
 * has one card, so it isn't here.
 */
export const CARD_KEYS = {
  home: ["net_worth", "road_to_legend", "compare"],
  "reports.cash_flow": ["cash_flow", "income_spending"],
  "reports.spending": ["where_it_went", "merchants", "pace", "compared"],
  "reports.net_worth": ["net_worth", "assets", "debt"],
  "reports.compare": ["rank", "wealth", "income_spending", "debt"],
} as const;

export type CardPage = keyof typeof CARD_KEYS;
/** Phone width has its own layout; "web" is everything wider. */
export type LayoutDevice = "web" | "phone";
/** One card's place: its order is its index in the list, and a hidden card keeps its slot. */
export type CardState = { key: string; hidden: boolean };

type StoredCards = components["schemas"]["CardItem"][];
type LayoutsResponse = components["schemas"]["CardLayoutsResponse"];

/**
 * A stored list made to match the cards this build has: unknown and repeated keys go, the stored
 * order and hidden flags stay, and a card the list lacks (added in a later release) goes in at its
 * default place, shown.
 */
export function reconcileCards(
  stored: StoredCards | undefined,
  defaults: readonly string[],
): CardState[] {
  const cards: CardState[] = [];
  for (const { key, hidden } of stored ?? [])
    if (key && defaults.includes(key) && !cards.some((c) => c.key === key))
      cards.push({ key, hidden: hidden ?? false });
  defaults.forEach((key, i) => {
    if (!cards.some((c) => c.key === key))
      cards.splice(i, 0, { key, hidden: false });
  });
  return cards;
}

export const defaultCards = (page: CardPage): CardState[] =>
  reconcileCards(undefined, CARD_KEYS[page]);

/** A copy with the card at `from` moved to `to`; the same list when either is off its ends. */
export function reorderCards(
  cards: CardState[],
  from: number,
  to: number,
): CardState[] {
  if (!cards[from] || !cards[to] || from === to) return cards;
  const next = [...cards];
  const [card] = next.splice(from, 1);
  next.splice(to, 0, card);
  return next;
}

/** One place up (-1) or down (1). */
export function moveCard(
  cards: CardState[],
  key: string,
  delta: -1 | 1,
): CardState[] {
  const from = cards.findIndex((c) => c.key === key);
  return reorderCards(cards, from, from + delta);
}

export const toggleCard = (cards: CardState[], key: string): CardState[] =>
  cards.map((c) => (c.key === key ? { ...c, hidden: !c.hidden } : c));

export const showCard = (cards: CardState[], key: string): CardState[] =>
  cards.map((c) => (c.key === key ? { ...c, hidden: false } : c));

export const sameCards = (a: CardState[], b: CardState[]): boolean =>
  a.length === b.length &&
  a.every((c, i) => c.key === b[i].key && c.hidden === b[i].hidden);

/** The keys of the cards that show, in order. */
export const shownKeys = (cards: CardState[]): string[] =>
  cards.filter((c) => !c.hidden).map((c) => c.key);

/**
 * Which layout this window uses, switching as it crosses the shell's phone width. Printing keeps
 * the screen's: paper is narrower than 900px, and print should match what was on screen.
 */
export function useLayoutDevice(): LayoutDevice {
  const now: LayoutDevice = useMediaQuery(DESKTOP_MEDIA_QUERY)
    ? "web"
    : "phone";
  const printing = useMediaQuery("print");
  const [onScreen, setOnScreen] = useState(now);
  if (!printing && onScreen !== now) setOnScreen(now);
  return printing ? onScreen : now;
}

/**
 * All of the person's layouts, once per session: they change only through the two mutations below.
 * One try, since a page falls back to its default order rather than wait on this.
 */
export function useCardLayouts() {
  return useQuery({
    queryKey: cardLayoutsQueryKey,
    queryFn: () => apiFetch<LayoutsResponse>("/api/v1/card-layouts"),
    staleTime: Infinity,
    retry: false,
  });
}

type Place = { page: CardPage; device: LayoutDevice };
type Layout = Place & { cards: CardState[] };

const pathOf = ({ page, device }: Place) =>
  `/api/v1/card-layouts/${page}/${device}`;

/** The cached layouts with one replaced, or removed when it has no cards. */
function remember(client: QueryClient, place: Place, cards?: CardState[]) {
  client.setQueryData<LayoutsResponse>(cardLayoutsQueryKey, (old) =>
    old
      ? {
          layouts: [
            ...(old.layouts ?? []).filter(
              (l) => l.page !== place.page || l.device !== place.device,
            ),
            ...(cards ? [{ ...place, cards }] : []),
          ],
        }
      : old,
  );
}

/**
 * What both mutations do to the cache: change it at once, so another page (or coming back to this
 * one) never shows the old layout, and ask the server again if the change failed or there was
 * nothing cached to change. The shared scope sends them one at a time, in order.
 */
function useLayoutMutation<T extends Place>(
  send: (place: T) => Promise<null>,
  cardsOf: (place: T) => CardState[] | undefined,
) {
  const client = useQueryClient();
  const refetch = () =>
    client.invalidateQueries({ queryKey: cardLayoutsQueryKey });
  return useMutation({
    scope: { id: "card-layouts" },
    mutationFn: send,
    onMutate: async (place) => {
      await client.cancelQueries({ queryKey: cardLayoutsQueryKey });
      remember(client, place, cardsOf(place));
    },
    onSuccess: (_, place) => {
      if (client.getQueryData(cardLayoutsQueryKey))
        remember(client, place, cardsOf(place));
      else void refetch();
    },
    onError: () => void refetch(),
  });
}

export const useSaveCardLayout = () =>
  useLayoutMutation<Layout>(
    (layout) =>
      apiFetch<null>(pathOf(layout), {
        method: "PUT",
        body: JSON.stringify({ cards: layout.cards }),
      }),
    (layout) => layout.cards,
  );

export const useResetCardLayout = () =>
  useLayoutMutation<Place>(
    (place) => apiFetch<null>(pathOf(place), { method: "DELETE" }),
    () => undefined,
  );

/** The same pause as the Reports layout's (useLayoutSections). */
const SAVE_DELAY_MS = 500;

const slotOf = ({ page, device }: Place) => `${page}/${device}`;

/**
 * Your own layout of one page on this device, and the saving of it. A change shows at once and is
 * sent when changes pause, or right away when the page, the device, or `enabled` changes, or the
 * page closes. A failed save keeps the change on screen and offers `retry`. Pass `enabled: false`
 * when the person can't change it (a guest) or an open saved report owns the cards: nothing is sent.
 */
export function usePageCardLayout(page: CardPage, enabled = true) {
  const device = useLayoutDevice();
  const layouts = useCardLayouts();
  const save = useSaveCardLayout();
  const clear = useResetCardLayout();
  const { mutate: sendSave, reset: forgetSave } = save;
  const { mutate: sendReset, reset: forgetReset } = clear;
  /** Changes made here, by page and device; they win over the cache, whose save may have failed. */
  const [edited, setEdited] = useState<Record<string, CardState[]>>({});
  const waiting = useRef<{
    layout: Layout;
    timer: ReturnType<typeof setTimeout>;
  } | null>(null);

  const flush = useCallback(() => {
    const { current } = waiting;
    if (!current) return;
    clearTimeout(current.timer);
    waiting.current = null;
    sendSave(current.layout);
  }, [sendSave]);

  const slot = slotOf({ page, device });
  // The cleanup runs before the next page, device, or owner takes over, and on leaving the page.
  useEffect(() => flush, [slot, enabled, flush]);

  /** Any page's cards on this device. */
  const cardsFor = (of: CardPage): CardState[] =>
    edited[slotOf({ page: of, device })] ??
    reconcileCards(
      layouts.data?.layouts?.find((l) => l.page === of && l.device === device)
        ?.cards,
      CARD_KEYS[of],
    );
  const cards = cardsFor(page);

  const show = (next: CardState[]) =>
    setEdited((now) => ({ ...now, [slot]: next }));
  const setCards = (next: CardState[]) => {
    if (!enabled) return;
    show(next);
    forgetReset();
    if (waiting.current) clearTimeout(waiting.current.timer);
    waiting.current = {
      layout: { page, device, cards: next },
      timer: setTimeout(flush, SAVE_DELAY_MS),
    };
  };
  /** Back to the default order with everything shown; the stored layout is deleted. */
  const reset = () => {
    if (!enabled) return;
    if (waiting.current) clearTimeout(waiting.current.timer);
    waiting.current = null;
    show(defaultCards(page));
    forgetSave();
    sendReset({ page, device });
  };

  const failedHere = (failed: Place | undefined) =>
    failed !== undefined && slotOf(failed) === slot;
  const resetFailed = clear.isError && failedHere(clear.variables);
  return {
    cards,
    cardsFor,
    device,
    /** True until your layouts have loaded; a failed load falls back to the default order. */
    isPending: layouts.isPending,
    setCards,
    reset,
    saveFailed: resetFailed || (save.isError && failedHere(save.variables)),
    retry: () =>
      resetFailed
        ? sendReset({ page, device })
        : sendSave({ page, device, cards }),
  };
}
