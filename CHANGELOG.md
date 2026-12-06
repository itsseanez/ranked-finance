# Changelog

## [0.3.0](https://github.com/itsseanez/ranked-finance/compare/v0.2.0...v0.3.0) (2026-12-06)


### Features

* **categories:** categorize transactions, match transfers, and review them ([828f83f](https://github.com/itsseanez/ranked-finance/commit/828f83fb3c1b4ad7f92052f96e1ab4c021a642ed))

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
