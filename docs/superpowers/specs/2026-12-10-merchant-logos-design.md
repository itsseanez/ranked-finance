# Merchant logos and category icons

Decided Dec 10, 2026. Status: approved Dec 10, 2026.

## Why

A list of transactions that is only text is hard to scan. Apps like Wealthfront start every row
with a picture: the merchant's logo when there is one, otherwise an icon for what was bought. We
want the same, so the eye can find "the Costco one" or "the gas ones" without reading every line.

## Goals

- Every transaction row shows a picture to the left of the merchant name, from every source
  (Plaid, SimpleFIN, file imports, hand entry, the demo seed).
- When the provider supplied a logo for that merchant, the picture is the logo.
- Otherwise it is an icon for the row's category (a cart for Groceries, a fuel pump for Gas).
- Once a merchant has a logo, every transaction from that merchant shows it, including older ones
  that were synced before this feature existed.

## Non-goals

- Choosing or uploading a logo by hand.
- Looking up logos from a logo service by merchant name (Clearbit, logo.dev, and so on).
- Icons anywhere other than transaction rows (category pickers, the Money screen's charts).
  The Money screen in v2 reuses the same row picture when it lists transactions.

## Anti-goals (a failure even if it works)

- The browser loading any image from a third party. Every page view would tell an outside server
  which merchants you shop at, and self-hosted installs promise nothing leaves the box.
- Sync getting slower or failing because a logo download is slow or broken.
- The server being tricked into fetching an arbitrary URL (SSRF).
- Color being the only signal: the category is always written as text; the picture is decorative.

## Constraints from the project

- Providers are swappable (ADR 0007): the logo arrives through the normalized `ProviderTransaction`,
  never as a Plaid field outside `sync/plaid`. SimpleFIN and imports supply none; the fallback is
  the category icon.
- Every query is scoped to `user_id`; which merchants you shop at is your data.
- Pages under 500 ms with 10 years of demo data; the new table's migration adds the index its
  query needs.
- New schema is a new Flyway file (the next is V24).
- Follows the bank-logo pattern decided Dec 7, 2026 (`docs/design.md`, "Bank logos";
  `InstitutionLogo`, `InstitutionMark`): fetched once on the server, stored as a small PNG,
  served from our own API with a private browser cache, and a fallback when there is none.

## Approaches considered

1. **Category icons only.** Every row gets an icon from `lucide-react`. No storage, no fetching,
   works for every source. But every Kroger and Costco row looks alike.
2. **Merchant logos, falling back to category icons (chosen).** Everything in 1, plus Plaid's
   merchant logo downloaded once per merchant and stored. Closest to Wealthfront. Costs a table,
   a download step after sync, and roughly 10–30 KB per merchant.
3. **The browser loads Plaid's logo URL directly.** Least work, but leaks your merchants to an
   outside server on every page view and breaks if the link dies. Ruled out.

The maintainer picked 2, built in two steps: category icons first, then logos on top.

## Design

### Step 1: category icons (frontend only)

- A shared component `frontend/src/components/TransactionMark.tsx` draws a 36 px rounded tile,
  the same size and shape as `InstitutionMark`'s `md` tile, with a category icon inside.
- **Each category group has its own tile color** (decided by the maintainer, Dec 10): all 19
  groups in `categories.json` (Income, Transfers, Housing, Food and dining, and so on) get a fixed
  color, and the icon is drawn in white or near-black, whichever contrasts more (at least 3:1, the
  WCAG figure for graphics), in both light and dark mode. Colors live in the same map as the
  icons. Neighbouring groups in a list should be easy to tell apart; a few groups may share a
  color, since the icon and the written category also tell them apart. Uncategorized is neutral
  gray.
- A map from category key to `lucide-react` icon lives next to it (`category-icons.ts`). Lookup
  order: the exact category key (`food.groceries`), then its group key (`food`), then a generic
  icon (a tag). Category keys come from `backend/src/main/resources/categories/categories.json`;
  a key the map doesn't know, now or after a future category is added, still gets its group's or
  the generic icon.
- A row with no category, or an AI suggestion not yet confirmed, shows the icon for whatever
  category text the row shows; an uncategorized row shows a neutral question-mark icon.
- The tile is `aria-hidden`: the merchant and category are written beside it.
- Account detail's `TransactionList` puts the tile to the left of the merchant and category
  column, between the date and the name.

### Step 2: merchant logos

**Provider data.** `ProviderTransaction` gains `merchantLogoUrl` (nullable). Plaid maps its
transaction `logo_url`, falling back to the first counterparty's `logo_url`. SimpleFIN and
imports pass null.

**Storage.** A new table, one row per merchant per user:

| column | notes |
|---|---|
| `id` | uuid primary key |
| `user_id` | owner |
| `merchant_key` | the existing normalized key from `transactions.merchant_key` |
| `image` | PNG bytes, `octet_length <= 262144`; null when the download failed |
| `tile_color` | `#rrggbb`, the tile background worked out from the logo; null with no image |
| `attempted_at` | when the last download was tried |

Unique `(user_id, merchant_key)`, which is also the index the row query joins on.

**Downloading.** After a sync stores its transactions (outside that transaction, so a slow logo
never holds up or rolls back the sync), the server collects the distinct merchant keys in the
batch that came with a logo URL and have no row yet, or have a failed row older than 30 days, and
downloads each:

- `https` only, to hosts on an allowlist from config (`app.merchant-logos.allowed-hosts`, default
  Plaid's merchant-logo host; check the exact host against Sandbox when building). No redirects.
- 5-second timeout; stops reading past 256 KB.
- Must start with the PNG signature; anything else counts as a failure.
- **Tile color** (decided by the maintainer, Dec 10: the tile matches the color the logo uses
  most). Worked out once, on download, with the JDK's `ImageIO` (no new dependency): count the
  logo's opaque pixels by color, after rounding colors into coarse buckets so anti-aliasing doesn't
  split a color, and take the most common. If that color covers the logo's edges (the logo has its
  own background), the tile uses it as is, so the logo looks full-bleed. If the logo is a mark on a
  transparent background, the tile uses a light tint of that color instead, so a one-color mark
  doesn't vanish into a tile of the same color *(my call; see the hand-off notes)*. A pure-math
  class, tested first with small generated images.
- A failure stores a row with a null image and `attempted_at`, so the server doesn't retry it on
  every sync. Failures are logged by merchant key only, never by URL query string.

**Serving.**

- The transaction rows API (Account detail's list) adds `merchantLogoId: uuid | null` and
  `merchantLogoColor: string | null`, from a
  left join on `(user_id, merchant_key)` where the image is not null.
- `GET /api/v1/merchant-logos/{id}` returns the PNG, scoped to the signed-in user, 404 when it
  isn't theirs or has no image, `Cache-Control: private, max-age=86400` (same as bank logos).

**Frontend.** `TransactionMark` takes `merchantLogoId` and the category key. When there is a logo
id it shows the image on `merchantLogoColor`; if the image fails to load it falls back to the category icon (the same
`onError` switch `InstitutionMark` uses).

### Docs

- `docs/design.md`: a "Merchant logos (decided Dec 10, 2026)" bullet next to "Bank logos",
  noting the Account detail mockup now has a picture on each row.
- A new ADR (0025) recording that the server fetches merchant images from an allowlisted host
  and stores them, rather than the browser loading them.

## Left to the builder

- Which `lucide-react` icon and which color each category group gets, within the contrast rule.
- The bucket size and edge rule for the logo color, within the behavior above.
- Whether the download runs in the sync job's thread after commit or as a queued step, as long as
  it never fails or delays the sync.
- Test shape, following CLAUDE.md: test first for the download guard (host allowlist, https,
  size cap, PNG check, no redirects) and the retry rule; a `@JdbcTest` for the join and the
  logo lookup's user scoping.
