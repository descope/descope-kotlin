# Changelog

## [0.26.0](https://github.com/descope/descope-kotlin/compare/0.25.0...0.26.0) (2026-12-24)


### Features

* add wallet APIs and present wallet requests from flows with Credential Manager ([#401](https://github.com/descope/descope-kotlin/issues/401)) ([62b1277](https://github.com/descope/descope-kotlin/commit/62b127768b49e6f40b966d3321527d392b9f3996))


### Bug Fixes

* don't crash on malformed flow bridge messages, and report unknown requests back to the flow ([#405](https://github.com/descope/descope-kotlin/issues/405)) ([df4cfcb](https://github.com/descope/descope-kotlin/commit/df4cfcbee95c0684777816db86ef7fd824f63ed8))
* **flows:** only exchange bridge messages with the flow page ([#413](https://github.com/descope/descope-kotlin/issues/413)) ([c983ab5](https://github.com/descope/descope-kotlin/commit/c983ab552d4c1b35b925e367084b0bc96835f83f))
* **flows:** retry loading the flow page after connection and server errors ([#414](https://github.com/descope/descope-kotlin/issues/414)) ([aa38ffa](https://github.com/descope/descope-kotlin/commit/aa38ffad903cb260f12d382e06430051d0fe0f0f))

## [0.25.0](https://github.com/descope/descope-kotlin/compare/0.24.0...0.25.0) (2026-12-05)


### Features

* add isExternalPasskey to AuthenticationResponse ([#392](https://github.com/descope/descope-kotlin/issues/392)) ([ee43912](https://github.com/descope/descope-kotlin/commit/ee4391208958ee6fc512617db291d12b32cc27e0))
* send x-descope-protocol-version 2 to support ML-DSA session tokens ([#402](https://github.com/descope/descope-kotlin/issues/402)) ([90b86a7](https://github.com/descope/descope-kotlin/commit/90b86a7503b2287f9ad4d79eba39ee98eeb98c88))

## [0.24.0](https://github.com/descope/descope-kotlin/compare/0.23.0...0.24.0) (2026-11-16)


### Features

* add OAuth and SSO web authentication via Custom Tabs ([#385](https://github.com/descope/descope-kotlin/issues/385)) ([7da000b](https://github.com/descope/descope-kotlin/commit/7da000bbb432ad3fe1aaf1a5d782fba7ec097fb0))
* replace deprecated EncryptedSharedPreferences session storage ([#388](https://github.com/descope/descope-kotlin/issues/388)) ([55289c8](https://github.com/descope/descope-kotlin/commit/55289c8450c6bf314512d6820ef39582a4adbb99))

## [0.23.0](https://github.com/descope/descope-kotlin/compare/0.22.0...0.23.0) (2026-10-19)


### Features

* return trace id in flow errors ([#378](https://github.com/descope/descope-kotlin/issues/378)) ([bab3f8b](https://github.com/descope/descope-kotlin/commit/bab3f8bd6014b52fc89e986962a0624728ca8a5b))

## [0.22.0](https://github.com/descope/descope-kotlin/compare/0.21.0...0.22.0) (2026-10-08)


### ⚠ BREAKING CHANGES

* fold session lifecycle into the session manager ([#370](https://github.com/descope/descope-kotlin/issues/370))

### Features

* **enchantedlink:** support enchanted link over SMS ([#360](https://github.com/descope/descope-kotlin/issues/360)) ([1cc8222](https://github.com/descope/descope-kotlin/commit/1cc82229f434c14b9ac90c1556550c70f94778de))


### Bug Fixes

* **deps:** update credentials to v1.6.0 ([#317](https://github.com/descope/descope-kotlin/issues/317)) ([f7dd657](https://github.com/descope/descope-kotlin/commit/f7dd6571b85b7d2c269054b5678f0afacfa4e35c))
* **deps:** update dependency androidx.browser:browser to v1.10.0 ([#313](https://github.com/descope/descope-kotlin/issues/313)) ([8e93f85](https://github.com/descope/descope-kotlin/commit/8e93f85f33b725a31a2a9dd85dc0a9ac50ae1b1e))
* **deps:** update dependency com.google.android.libraries.identity.googleid:googleid to v1.2.1 ([#375](https://github.com/descope/descope-kotlin/issues/375)) ([c44f0c2](https://github.com/descope/descope-kotlin/commit/c44f0c2edf49d438ed8345c9724049b627c237d6))
* **deps:** update kotlinx-coroutines monorepo to v1.11.0 ([#321](https://github.com/descope/descope-kotlin/issues/321)) ([307c329](https://github.com/descope/descope-kotlin/commit/307c3295d58d2ee0931a2ad0a0fbb382305db2b1))
* isolate session listener failures and add a network timeout ([#373](https://github.com/descope/descope-kotlin/issues/373)) ([3dac14e](https://github.com/descope/descope-kotlin/commit/3dac14ee4cbcc103abff558f69eb14d761fd20a0))
* session lifecycle leak and duplicate concurrent refreshes ([#366](https://github.com/descope/descope-kotlin/issues/366)) ([bcff2a7](https://github.com/descope/descope-kotlin/commit/bcff2a7a332727ed35d82f5e36a9ce8d2e61456c))
* stop periodic session refresh while app is in background ([#374](https://github.com/descope/descope-kotlin/issues/374)) ([371d9b4](https://github.com/descope/descope-kotlin/commit/371d9b4edc10ebcf7270081ff74fd5a168df7a9b))


### Code Refactoring

* fold session lifecycle into the session manager ([#370](https://github.com/descope/descope-kotlin/issues/370)) ([2583a2a](https://github.com/descope/descope-kotlin/commit/2583a2ab933d3b0ee5acc1cd632ede3d4a8af9b3))

## [0.21.0](https://github.com/descope/descope-kotlin/compare/0.20.0...0.21.0) (2026-09-02)


### Features

* **flows:** opt-in sendSessionToken to expose session JWT claims to flows ([#356](https://github.com/descope/descope-kotlin/issues/356)) RELEASE ([dfcf9ed](https://github.com/descope/descope-kotlin/commit/dfcf9ed4052b39d358afb0686cb879798233cef4))

## [0.20.0](https://github.com/descope/descope-kotlin/compare/0.19.2...0.20.0) (2026-08-12)


### Features

* expose flowOutput on AuthenticationResponse ([#338](https://github.com/descope/descope-kotlin/issues/338)) ([0742859](https://github.com/descope/descope-kotlin/commit/07428594f8e0ccbf270ff018f0a27a09f172e25d))
* Log and return CF-Ray response header in API failures ([#322](https://github.com/descope/descope-kotlin/issues/322)) ([996acf0](https://github.com/descope/descope-kotlin/commit/996acf06f095e9f5512730c7758e40fc5bb106a9))

## [0.19.2](https://github.com/descope/descope-kotlin/compare/0.19.1...0.19.2) (2026-08-04)


### Bug Fixes

* fall back to generic browser check when url resolution fails ([#344](https://github.com/descope/descope-kotlin/issues/344)) ([976588f](https://github.com/descope/descope-kotlin/commit/976588fc17b8f70c6f3ecb798bc0b08caa21339b))

## 0.19.1

### Features

- Add support for push authentication (#308)
- Expose `externalToken` on `AuthenticationResponse` (#336)
- Flow: native cancellation signals and typed bridge errors (#329)

---

Entries below `0.19.1` were tracked manually. From the next release onward this
file is generated automatically by [release-please](https://github.com/googleapis/release-please)
from Conventional Commit messages.
