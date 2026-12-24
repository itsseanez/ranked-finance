# Changelog

## [0.5.0](https://github.com/itsseanez/ranked-finance/compare/v0.4.0...v0.5.0) (2026-12-24)


### Features

* add households and the command bar ([#75](https://github.com/itsseanez/ranked-finance/issues/75)) ([c7c1e66](https://github.com/itsseanez/ranked-finance/commit/c7c1e6678201137ca35700f2ec822cf2a6e2351c))
* add how you compare (5c) ([#78](https://github.com/itsseanez/ranked-finance/issues/78)) ([276afdd](https://github.com/itsseanez/ranked-finance/commit/276afdd19bc46e136c4af155ce4b3086f7595210))

## [0.4.0](https://github.com/itsseanez/ranked-finance/compare/v0.3.0...v0.4.0) (2026-12-23)


### ⚠ BREAKING CHANGES

* **ranks:** use one 7% return estimate instead of three views
* **ranks:** platinum is debt only, and three estimate views ([#61](https://github.com/itsseanez/ranked-finance/issues/61))

### Features

* **accounts:** delete accounts permanently and manage them from settings ([962e8dc](https://github.com/itsseanez/ranked-finance/commit/962e8dc9a1ab82d075fc10be767694400b478ade))
* **plan:** plan steps, personal goals, and plan dates for ranks ([4b6633e](https://github.com/itsseanez/ranked-finance/commit/4b6633e9aeea54f03d853dea35e858f6b49f4b9a))
* **ranks:** platinum is debt only, and three estimate views ([#61](https://github.com/itsseanez/ranked-finance/issues/61)) ([7267fe6](https://github.com/itsseanez/ranked-finance/commit/7267fe6ad302b44cfc0576765fad294a821adb1b))
* **ranks:** use one 7% return estimate instead of three views ([7ca210f](https://github.com/itsseanez/ranked-finance/commit/7ca210ff270e7f2c06d73e70b2e4ce8c6ee9cad9))
* **web:** accounts panel with 30-day lines, add flow, and pop-up keys ([19d4bec](https://github.com/itsseanez/ranked-finance/commit/19d4bec8db79de617a8d2c1d41041be896da5413))
* **web:** reports page with saved reports, layouts, and running totals ([92ecd0c](https://github.com/itsseanez/ranked-finance/commit/92ecd0cc55d82b920189e0956e899ebd40f89ed7))


### Bug Fixes

* **ci:** stop background timers and autovacuum from stalling tests ([be52049](https://github.com/itsseanez/ranked-finance/commit/be52049b6d497e5c5f85a21c4406bde9e40fdb7c))


### Performance Improvements

* **accounts:** read the latest snapshot per account by index ([06cc070](https://github.com/itsseanez/ranked-finance/commit/06cc07048284d578582f235941f24cc13dfae53a))

## [0.3.0](https://github.com/itsseanez/ranked-finance/compare/v0.2.0...v0.3.0) (2026-12-12)


### ⚠ BREAKING CHANGES

* **ranks:** earn ranks at once and drop only after each rule's grace period

### Features

* **categories:** categorize transactions, match transfers, and review them ([828f83f](https://github.com/itsseanez/ranked-finance/commit/828f83fb3c1b4ad7f92052f96e1ab4c021a642ed))
* **networth:** add daily snapshots, net worth, home, and account detail ([5dc5d59](https://github.com/itsseanez/ranked-finance/commit/5dc5d5968db9caea590c5d463a9f61453d9a94bb))
* **ranks:** earn ranks at once and drop only after each rule's grace period ([947b628](https://github.com/itsseanez/ranked-finance/commit/947b62881c38d60bf49f1c7485066ebed9374f9a))
* **ranks:** evaluate ranks daily and show the ladder ([1fbc43e](https://github.com/itsseanez/ranked-finance/commit/1fbc43eba1f0742c38954d972f7d4927111d193b))
* **ranks:** match expert rank math for expenses, payroll contributions, and pre-tax money ([ef43f26](https://github.com/itsseanez/ranked-finance/commit/ef43f26c229cd14908eba5f288027da60b722e74))
* **ranks:** scale ranks with expenses, date each rank, and add dark mode ([#48](https://github.com/itsseanez/ranked-finance/issues/48)) ([2817cfd](https://github.com/itsseanez/ranked-finance/commit/2817cfd72253ab47f11677fccae0c4a7922f899c))
* **web:** add an accounts page and an add-account pop-up ([0ee1ec6](https://github.com/itsseanez/ranked-finance/commit/0ee1ec66cf1702ac1c95abd6485ac35e34ba4aed))
* **web:** offer always do this after changing a category on account detail ([e74ef54](https://github.com/itsseanez/ranked-finance/commit/e74ef5472d10b8a7756ffb035c422332fafd97c1))
* **web:** open account settings on that account and go back from detail ([dd3af8b](https://github.com/itsseanez/ranked-finance/commit/dd3af8b68d231294b23b56a7b308ee764c8af72f))
* **web:** pick a main category first, then its subcategory ([6ce7edc](https://github.com/itsseanez/ranked-finance/commit/6ce7edc9e4b6f8a52b3a62ec87a77025054efbb2))
* **web:** show bank logos beside accounts and add links on home cards ([53adc65](https://github.com/itsseanez/ranked-finance/commit/53adc65949a4970dc80e37e6f01727e6c686031e))
* **web:** show merchant logos and category icons on transactions ([6566ef8](https://github.com/itsseanez/ranked-finance/commit/6566ef8aef23b751ccbfd8ea93807c61d6752df7))


### Bug Fixes

* **categories:** file interest deposits as interest income, not transfers ([aedc08c](https://github.com/itsseanez/ranked-finance/commit/aedc08c6efe3d59e9d7512fae279997455f66ec5))
* **categories:** file own-account transfers and rent under starter rules ([743504e](https://github.com/itsseanez/ranked-finance/commit/743504e59a404138d1756a65574a57850528b42e))

## [0.2.0](https://github.com/itsseanez/ranked-finance/compare/v0.1.0...v0.2.0) (2026-12-06)


### Features

* **accounts:** add manual accounts, error codes, and a least-privilege db user ([68970d9](https://github.com/itsseanez/ranked-finance/commit/68970d98685603fe072b309cd39e7b626ebff24c))
* **sync:** link plaid sandbox banks and sync them from verified webhooks ([cc4b3d0](https://github.com/itsseanez/ranked-finance/commit/cc4b3d080178bd717660af7f70038b5fdc8685bd))

## 0.1.0 (2026-11-24)


### Features

* **auth:** generate the setup code when SETUP_CODE isn't set ([0557e92](https://github.com/itsseanez/ranked-finance/commit/0557e92167684ba691966338620f7995e5493944))
* **auth:** passkey-first sign-in with first-run setup code  ([4fe844f](https://github.com/itsseanez/ranked-finance/commit/4fe844f08a8d388887a212c391f7b4fa067a561d))
* **user:** add /api/v1/me and OpenAPI spec ([3e7e132](https://github.com/itsseanez/ranked-finance/commit/3e7e132af9853fa76526012d1974981a91e95d17))
* **user:** add user repository with single-owner rule ([9e5b3e9](https://github.com/itsseanez/ranked-finance/commit/9e5b3e96043d57ca5e99896fe354e28c71763dec))
* **web:** app shell with sidebar, top bar, page stubs  ([d908323](https://github.com/itsseanez/ranked-finance/commit/d908323d88c1c7eef8e548c82f4126950bcd22bf))
* **web:** passkey login and auth gate ([8b42442](https://github.com/itsseanez/ranked-finance/commit/8b4244299e24010a9f1312d059409df3875b8534))


### Bug Fixes

* **auth:** close passkey registration to leftover setup sessions ([ad5d49c](https://github.com/itsseanez/ranked-finance/commit/ad5d49c11d8d3093f23a9c2a0cca8ba346479a63))
* **auth:** fix fresh-browser sign-in, anonymous errors, and setup reopening ([62159e3](https://github.com/itsseanez/ranked-finance/commit/62159e395b97a3fd5c1a8a2ddf57e10c51378a9c))
* **auth:** require a passkey sign-in after setup and close review follow-ups ([d740734](https://github.com/itsseanez/ranked-finance/commit/d740734bd68f5d561a46499814d175e9adf60f8d))
