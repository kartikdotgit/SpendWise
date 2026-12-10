# SpendWise Agent Instructions

## Git & Contributor Identity

- **Only `kartikdotgit` (`Kartik Deshpande <kartikdeshpande15@gmail.com>`)** may be used to author, commit, or push changes to SpendWise.

## Semantic Versioning (`MAJOR.MINOR.PATCH`)

This repository uses Semantic Versioning (`MAJOR.MINOR.PATCH`) for all releases and completed code changes. Also follow the global `semantic-versioning` skill.

### Canonical Version Source
- **File:** `app/build.gradle.kts` (`android.defaultConfig`)
  - `versionName = "X.Y.Z"`
  - `versionCode = <int>` (increment monotonically by `+1` on every `versionName` bump)
- **Runtime UI:** `SettingsHomeScreen.kt` and `SettingsSubScreens.kt` (`AboutScreen`) read `versionName` dynamically from `PackageInfo`. Do not hardcode app version strings in Kotlin or XML resources.

### When & How to Bump
Whenever you complete a **bug fix**, **feature**, or **breaking change** in SpendWise (unless the user explicitly asks to skip bumping):

1. **Classify the highest-impact change:**
   - **MAJOR (`X+1.0.0`)** — Breaking changes: destructive or non-migrating Room schema change, incompatible JSON backup schema change (`format` / `version` breaking restores of older exports), `applicationId` change, or breaking removal of core behavior.
   - **MINOR (`X.Y+1.0`)** — Backwards-compatible new features: new screens, engines, notification/statement parsers, widgets, settings, or additive Room migrations for new capabilities. (Resets `PATCH` to `0`.)
   - **PATCH (`X.Y.Z+1`)** — Backwards-compatible bug fixes: calculation, audit, importer, or listener fixes, security hardening, crash fixes, or UI/motion polish.
   - **No bump** — Pure documentation, test-only additions, or agent-config edits (unless preparing a release).
2. **Avoid double-bumping in one uncommitted task:** If `app/build.gradle.kts` already has an unreleased bump in the current working tree, only escalate `versionName` if a higher tier applies (e.g., `PATCH -> MINOR` or `MINOR -> MAJOR`) without incrementing `versionCode` twice.
3. **Update `CHANGELOG.md`:** Add or update the `## [X.Y.Z] - YYYY-MM-DD` section using Keep a Changelog categories (`Breaking Changes`, `Added`, `Changed`, `Fixed`, `Security`).
4. **Release Docs (`README.md`):** Keep `README.md`'s download badge (`vX.Y.Z`), `SpendWise.vX.Y.Z.apk` filename, and Room schema / package overview synced whenever bumping `versionName` in `app/build.gradle.kts` (unless asked otherwise).
5. **Verify:** Run `./gradlew testDebugUnitTest` after updating `app/build.gradle.kts` and code changes.
