# Building MultiMed

How to build, test and release the app. For using it, see the [README](README.md); for what it
does and why, the spec in [docs/PLAN.md](docs/PLAN.md) and the build order in
[docs/MILESTONES.md](docs/MILESTONES.md).

## Requirements

- JDK 21, in `JAVA_HOME`.
- The Android SDK (platform 36 and its build tools), found through `ANDROID_HOME` or `sdk.dir` in
  a `local.properties` file at the repository root (gitignored). Android Studio sets up both.

The Gradle wrapper (`./gradlew`) downloads Gradle itself.

## Build and test

```sh
./gradlew testDebugUnitTest lintDebug assembleRelease
```

This runs the JVM unit tests, lint (warnings fail the build) and builds the release APK at
`app/build/outputs/apk/release/app-release.apk`. Run it before calling a change done.

Other useful tasks:

| Task | What it does |
|---|---|
| `./gradlew assembleDebug` | Debug APK at `app/build/outputs/apk/debug/app-debug.apk`. |
| `./gradlew installDebug` | Builds and installs the debug APK on the connected device or emulator. |
| `./gradlew testDebugUnitTest --tests '*ScheduleRulesTest*'` | One test class. |

The debug build has its own signing key, so it cannot be installed over a release build (or the
other way round) without uninstalling first, which deletes the app's data. Export a backup first
if it matters.

## Version

The version comes from the release tag. Pass it with `-PappVersion=X.Y.Z`; without it the build
is `0.0.0`. Never edit `versionName` or `versionCode` in `app/build.gradle.kts`: both are derived
from `appVersion`.

## Signing

A release APK only installs over a previous install signed with the same key, so release builds
must always use the same one.

- **Locally**, create a gitignored `keystore.properties` at the repository root:

  ```properties
  storeFile=<path to your .jks keystore>
  storePasswordFile=<path to a text file holding the keystore password>
  keyAlias=<key alias>
  # optional, when the key password differs from the store password:
  # keyPasswordFile=<path to a text file holding the key password>
  ```

- **In CI**, the `SIGNING_STORE_FILE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and
  `SIGNING_KEY_PASSWORD` environment variables take precedence.

Without either, `assembleRelease` falls back to the debug key. Such an APK cannot update an
install signed with the release key.

## CI and releases

- **Build APK** (`.github/workflows/build.yml`) runs only when started by hand
  (`workflow_dispatch`): tests, lint and a debug-signed APK as an artifact. It has no push or pull
  request triggers, to save Actions minutes; keep it that way.
- **Release** (`.github/workflows/release.yml`) runs on a `vX.Y.Z` tag pushed from `master`. It
  builds the APK with `-PappVersion` from the tag, signs it with the keystore from the
  `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
  `ANDROID_KEY_PASSWORD` secrets of the GitHub environment `release`, fails if the result is
  debug-signed, and publishes `multimed-vX.Y.Z.apk` on the GitHub release. It also publishes the
  bundle for Google Play, `multimed-vX.Y.Z.aab`, and fails if its key is not the APK's.

User-visible changes add a fragment to `changelog.d/` (`<branch>.<type>.md`, type one of added,
changed, deprecated, removed, fixed, security); a release merges them into `CHANGELOG.md`.

## Project layout

- `app/`: the Android app (`com.rangelreale.multimed`; Kotlin, Jetpack Compose, minSdk 31,
  targetSdk 36).
- `app/schemas/`: the exported Room schemas; every database version bump needs a migration,
  covered by `MigrationTest`.
- `play/`: texts, pictures and form answers for Google Play; see [play/README.md](play/README.md).
- `docs/`: the spec, the milestones and the README screenshots.
- `site/`: the project site on GitHub Pages (see [Project site](#project-site)).

[CLAUDE.md](CLAUDE.md) describes the architecture and the rules for changing the code.

## Project site

The page at <https://rrgmc.github.io/multimed/> is `site/` (plain HTML and CSS, no build step), in English and, under `site/pt-br/`, Brazilian
Portuguese: change both pages together.
`.github/workflows/pages.yml` copies in `docs/screenshots` and `docs/icon.png` and publishes it
whenever any of these change on `master`, or on demand. To preview it, copy the same files into a
folder and serve it, for example with `python -m http.server`.
