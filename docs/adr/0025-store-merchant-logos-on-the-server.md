# 0025. Store merchant logos on the server

- **Status:** Accepted
- **Date:** 2026-12-10

## Context
Plaid sends a `logo_url` with many transactions, and Account detail shows a logo beside each merchant. A logo URL points at a third-party host, so how the image reaches the screen matters: it can leak which merchants you shop at, break when the link dies, and, if the server fetches it, become a way to make the server request arbitrary URLs (SSRF). Options considered:

- **The browser loads the logo URL directly.** Rejected. Every page view would tell an outside server which merchants you shop at, which a self-hosted install promises never happens, and the image disappears when the link dies.
- **A logo lookup service by merchant name (Clearbit, logo.dev, and so on).** Rejected. It sends merchant names to another outside party, adds a paid dependency, and breaks provider swappability, since SimpleFIN and imports would need the same lookup.

## Decision
The server downloads each merchant's logo once, from an allowlisted host, and stores it in `merchant_logos`; the browser loads it only from our own API. A download must be https, on a host in `app.merchant-logos.allowed-hosts` (env `MERCHANT_LOGO_HOSTS`, default `plaid-merchant-logos.plaid.com`), follow no redirects, finish within one 5-second deadline, be at most 256 KB, start with the PNG signature, and be at most 1024 by 1024 pixels. Downloads run on a dedicated background thread after the sync commits, at most 100 per sync, so a slow or broken host never delays or fails a sync. A failure is stored and retried after 30 days.

## Consequences
- Roughly 10-30 KB per merchant per user in the database, and a table whose migration adds the lookup index.
- No third party sees which merchants you shop at, and the allowlist plus size, time, and dimension limits keep the fetch from being abused.
- If Plaid changes the host its logos come from, no logos arrive until the allowlist is updated; rows then fall back to category icons, so nothing breaks.
- A merchant's logo is fetched once and not refreshed, so a rebrand shows the old logo until it is replaced by hand.
