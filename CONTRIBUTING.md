# Contributing to WhatCode

Contributions and pull requests are welcome! If you want to ask a question or talk an idea through before opening a
PR, you can join the [Discord server](https://discord.gg/bJxwDj492x).

## Branches

| Branch | What it holds | How it changes |
| --- | --- | --- |
| `nightly` | development | commits and merged pull requests |
| `main` | the latest stable release | only the **Stable release** workflow |

**Never commit to, push to or merge into `main`.** This includes documentation and urgent fixes: they go to
`nightly` and reach `main` with the next release. The `badges` branch is written by a workflow; leave it alone too.

The nightly release is tagged `nightly-build`. An old clone may still have a tag called `nightly`, and if Git says the name is
ambiguous, spell out the branch: `git push origin HEAD:refs/heads/nightly`.

## Pull request process

1. Fork the repository and create a branch from `nightly` (for example, `fix/editor-indent` or `feat/new-shortcut`).
2. Keep each pull request focused on one change so it is easy to review.
3. Add or update unit tests for logic that can run without a device, and run `./gradlew test` locally.
4. Open a pull request against `nightly` and fill out the
   [pull request template](.github/pull_request_template.md):
   - **Summary** — what changed and why.
   - **Related issue** — link any relevant issue or discussion.
   - **Type of change** — check all that apply.
   - **How was this tested?** — unit tests, build check, and device/emulator testing where relevant.
   - **Screenshots** — include before/after images for UI changes.
   - **Checklist** — confirm conventions, plugin SDK/docs updates, and native rebuilds when applicable.

GitHub runs `./gradlew test` and CodeQL automatically on pull requests. A pull request opened against `main` is moved to `nightly`.

## Where things are

The app's code lives in `app/src/main/kotlin/com/whatcode/`, one folder per area. The full list is in the
[project structure](STRUCTURE.md). The short version:

| You want to change...                              | Look in            |
| -------------------------------------------------- | ------------------ |
| screen reader labels, touch targets, modal focus   | `accessibility/`   |
| wide-screen docked sidebar, hardware shortcuts     | `adaptive/`        |
| APK inspector, archives, hex viewer                | `apk/`             |
| the API tester                                     | `api/`             |
| optional AI assistant                              | `assistant/`       |
| keeping terminal, previews and jobs alive          | `background/`      |
| streaming large-file viewer and editor             | `bigfile/`         |
| the SQLite database viewer                         | `db/`              |
| DAP debugging, breakpoints, step bar, variables    | `debug/`           |
| Share diagnostics report and redaction             | `diagnostics/`     |
| typing, brackets, indentation, highlighting        | `editor/`          |
| the file explorer and sidebar                      | `explorer/`        |
| opening, saving and reopening files                | `files/`           |
| Git client, diffs, conflicts, commit graph         | `git/`             |
| GitHub and GitLab pull/merge requests and CI       | `hosting/`         |
| the extra keys above the keyboard                  | `keys/`            |
| language servers, problems, hierarchy, hints       | `lsp/`             |
| the command palette                                | `palette/`         |
| running process registry and controls              | `processes/`       |
| the SQL schema editor                              | `schema/`          |
| FTP, FTPS, SFTP, SSH shell and remote LSP          | `remote/`          |
| Run, static page server, web view and console      | `run/`             |
| search and replace in files, Find file             | `search/`          |
| a Settings screen, backup or settings sync         | `settings/`        |
| project tasks (`whatcode.tasks.json`)              | `tasks/`           |
| terminal emulator, Alpine setup, Termux bridge     | `terminal/`        |
| Termux files screen and Trash                      | `termuxfiles/`     |
| colors, light and dark mode, icons                 | `ui/`              |
| updates, the About page, release notes display     | `update/`          |
| plugins: manifest, permissions, installing, API    | `plugins/`         |
| the crash report screen                            | `CrashReport.kt`, `CrashActivity.kt` |
| the main editor screen, tabs, saving               | `MainActivity.kt`  |
| the local Go terminal, file, git and job server    | `terminal-server/` |
| the plugin script engine (QuickJS and its bridge)  | `js-engine/`       |
| the RAR reader (libarchive and its bridge)         | `rar/`             |
| plugin API types and the plugin template           | `plugin-sdk/`      |
| a help page                                        | `docs/` (see `docs/README.md`) |
| the website                                        | `site/`            |
| UI text strings and locale config                  | `app/src/main/res/values/strings*.xml`, `app/src/main/res/xml/locales_config.xml` |

Put new user-facing text in the matching `strings*.xml` file rather than hardcoding it in Kotlin. A new file goes in
the folder of the area it belongs to, with the matching `package` line
(`package com.whatcode.editor` for a file in `editor/`). A new screen must also be listed in
`app/src/main/AndroidManifest.xml`, using its folder, for example `.settings.TabsActivity`.

## Build and test

Needs JDK 17 or newer and the Android SDK (platform 35).

```sh
./gradlew assembleDebug   # builds app/build/outputs/apk/debug/app-debug.apk
./gradlew test            # runs the unit tests in app/src/test
```

If you change the plugin API (a permission, an event, a hook, an icon or an error name), change
`plugin-sdk/whatcode.d.ts` in the same commit: a unit test fails when they differ. A new permission or a new call
also needs its page in `docs/06-plugins/` (the table in `02-plugin-permissions.md` and `06-plugin-api.md`). After
changing `js-engine/`, run `scripts/build-js-engine.sh`. Native files are not committed: Gradle builds the missing ones (and the terminal server again when its sources or version change) with `scripts/build-native.sh`, which needs an Android NDK (on Termux, `clang`, `ndk-multilib`, `llvm`, `binutils` and `make`) and Go.

Rules that can be tested without a device (typing, highlighting) belong in plain Kotlin classes with a test next to
them, as `TypingLogic` and `Highlighter` do.
