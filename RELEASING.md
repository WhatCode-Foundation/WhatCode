# Releasing

Two channels, both published as GitHub Releases and listed on the website:

| Channel | Workflow | Runs | Release |
| --- | --- | --- | --- |
| Nightly | `.github/workflows/nightly.yml` | on every push to the `nightly` branch | one pre-release tagged `nightly-build`, deleted and recreated each time |
| Stable | `.github/workflows/release.yml` | by hand only | one release per version, tagged `vX.Y.Z`, marked "latest" |

Both release workflows build with Gradle (`./gradlew :app:assembleRelease`), passing the version and build number as `-PversionName` and `-PversionCode`. The release key reaches Gradle through the `KEYSTORE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` environment variables.

## What the in-app updater relies on

The app updates itself from these same releases (see `app/src/main/kotlin/com/whatcode/update/Updater.kt`), so keep these conventions:

- The repository is passed to the build as `-PgithubRepo=owner/name` and read by the app from its manifest.
- A **nightly** app reads the release tagged `nightly-build`. The build number comes from the release title, `Nightly X.Y.Z-nightly.N`, and is compared with the installed build number.
- A **stable** app reads the latest non-pre-release. The version comes from its `vX.Y.Z` tag and is compared with the installed version name.
- Each release carries a universal `.apk` and one for each processor type (`-arm64-v8a`, `-armeabi-v7a`, `-x86_64`, `-x86`), each with a `.apk.sha256` file in `sha256sum` format next to it. The app updates from the universal one and checks the download against its file.
- The release description (Markdown) is what the app shows as the release notes. Plain Markdown is fine; the app renders headings, lists, bold, code and links.

The website (`site/`) is deployed by `.github/workflows/site.yml` from `main`, so it changes with each stable release, as well as on GitHub Discussions events, every six hours and when run manually. It reads the releases from the GitHub API in the visitor's browser, so publishing a release needs no site rebuild.

### Forums

The **Forums** pages show the repository's GitHub Discussions inside the site: categories, discussions, comments and replies, answers, polls, labels, reactions and people. GitHub only serves Discussions through its GraphQL API, which needs a token even for a public repository, so a visitor's browser cannot ask for them. Instead `npm run discussions` (`site/scripts/fetch-discussions.mjs`) copies them into `site/public/discussions.json` while the site is built, and the pages read that file.

- Turn on **Discussions** in the repository settings (Settings > General > Features). With it off, the Forums page says there is nothing to show.
- The workflow already has the permission it needs (`discussions: read`) and uses its own `GITHUB_TOKEN`; there is nothing to set up.
- It rebuilds the site when a discussion or comment is created, edited, deleted, labelled, pinned, locked or answered, and every six hours (reactions and upvotes send no event). A new reply shows on the site a minute or two after it is posted.
- Posting still happens on GitHub: the pages link to it ("Start a discussion", "Reply on GitHub"). A static site cannot write to GitHub.
- If GitHub cannot be reached while building, the build fails and the published site stays as it was; it never publishes an empty forum by mistake.
- Locally, `GH_TOKEN=... npm run discussions` fills in the file (a token that can read the repository, and a `github.com` `origin` remote or `VITE_GITHUB_REPO`). `discussions.json` is not committed.

### Plugins

The **Plugins** pages of the website show the public plugin list, which lives in a separate repository, [whatcode-plugins](https://github.com/WhatCode-Foundation/whatcode-plugins). Like the Forums, they are copied in while the site is built, so a new plugin shows up within about six hours (the schedule above), and the app reads the list itself and is never behind the site. If the list cannot be read while building, the Plugins pages are left out quietly rather than failing the build.

Three things change together when the plugin API changes, and none of them is part of a release workflow:

- `plugin-sdk/whatcode.d.ts` holds the TypeScript definitions. A unit test fails when it differs from the app's permissions, events, hooks, icons and error codes, so it cannot be forgotten.
- `plugin-sdk/package.json` holds the version of the `whatcode-plugin-sdk` package on npm. It has its own number (it is not `VERSION`): raise it when the definitions or the template change, add an entry for it to `plugin-sdk/CHANGELOG.md` (which is published with the package), and publish the `plugin-sdk/` folder with `npm publish`.
- No native programs or libraries are committed. Gradle builds them from `js-engine/`, `rar/`, `terminal-server/` and `third_party/` with `scripts/build-native.sh`, using the NDK and Go that the GitHub runners have.
- F-Droid builds from a release tag with [fdroid/com.whatcode.yml](fdroid/com.whatcode.yml). `VERSION_CODE` is the version number of that build; the release workflow sets it with `VERSION`, and **Sync versions** ([version.yml](.github/workflows/version.yml)) keeps it and the recipe in step afterwards. It builds with `githubRepo` empty, which turns the app's own updater off. **Stable release** first builds that recipe with F-Droid's tools ([fdroid.yml](.github/workflows/fdroid.yml)) and stops if it fails.

The documentation for plugins is in `docs/06-plugins/` and should be updated with the API (see `CONTRIBUTING.md`).

### Code scanning

`.github/workflows/codeql.yml` runs CodeQL on pushes and pull requests to `nightly` and `main`, and every Friday, for the workflows, Go, Java and Kotlin, JavaScript and TypeScript, and Python. The Java and Kotlin scan builds the app by hand (`./gradlew --no-daemon --no-build-cache :app:assembleDebug`), because the automatic build fails for this project.

## One-time setup

**1. Signing key.** Android only installs an update if it is signed with the same key as the installed app, so create one key and keep it.

```sh
keytool -genkeypair -keystore release.keystore -alias whatcode \
  -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 release.keystore
```

Use the same password for the keystore and the key (PKCS12 keystores ignore a separate key password). Back up `release.keystore` and the password somewhere safe. If they are lost, every user has to uninstall before they can update.

Add four repository secrets (Settings > Secrets and variables > Actions):

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | output of the `base64` command above |
| `ANDROID_KEYSTORE_PASSWORD` | the keystore password |
| `ANDROID_KEY_ALIAS` | `whatcode` |
| `ANDROID_KEY_PASSWORD` | the same password |

Without these the workflows still run, but sign with the debug key and print a warning. Each CI run generates a new debug key, so such a build cannot update the previous one, and the in-app updater cannot install it either.

**2. GitHub Pages.** Settings > Pages > Source: **GitHub Actions**. The site is then at `https://<owner>.github.io/<repo>/`.

### Protecting main

Nobody can push to `main`, admins included. Only the **Stable release** workflow can, with a deploy key.

1. Make a key pair: `ssh-keygen -t ed25519 -N "" -C whatcode-release -f release_key`
2. Settings > Deploy keys > Add deploy key: paste `release_key.pub` and tick **Allow write access**. If deploy keys
   are turned off, an organisation owner has to allow them in the organisation's settings first.
3. Settings > Secrets and variables > Actions: add the secret `RELEASE_DEPLOY_KEY` with the whole of `release_key`.
4. Delete both key files.
5. Settings > Rules > Rulesets: add a branch ruleset that targets the default branch, with **Restrict updates**,
   **Restrict deletions** and **Block force pushes**. Its bypass list holds **Deploy keys** and nothing else.

Every deploy key with write access can bypass the rule, so keep this the only one. An admin can still edit or turn
off the ruleset; it stops pushes, not a deliberate change to the settings.

## Release notes

`RELEASE_NOTES.md` (repository root) holds the notes for the next stable release. **You write them by hand**; nothing fills them in from commits. It has these sections: **✨ Newly added**, **🚀 Improved**, **⚙️ Changed**, **🧩 Bug fixes**, **🧹 Removed** and **🔧 Under the hood**.

- Add bullet points under the sections that apply and leave the others empty; empty sections are left out of the release.
- You may add a section of your own for a release, such as **🔌 Plugins** or **📚 Documentation**: add a `## ` heading with its bullets, in the place where it should read. Any heading with something under it is kept, and `python3 scripts/release-notes.py reset` after publishing puts the six standard sections back.
- Markdown works: **bold**, `code` and links. `@user`, `#123` and bare GitHub links become links in the app.
- `scripts/release-notes.py` is only a helper: `body --version X` prints the release description made from the file, and `reset` puts the empty template back.

The stable release uses this file as the release description, and the app shows the same text on its update screen and its **What's new** page, and the website lists it on its **Changelog** page. Nightly releases only say which commit they were built from.

## Publishing a stable release

Development happens on `nightly`; `main` holds the latest stable release and only this workflow changes it
(see [Branches](CONTRIBUTING.md#branches)).

1. Write the notes in `RELEASE_NOTES.md` on `nightly`.
2. Actions > **Stable release** > Run workflow, leaving the branch on `main`. Leave the version empty to publish the
   one in `VERSION`, and choose what comes next (patch, minor or major), or type the next version.
3. The workflow runs the unit tests, builds `nightly`, moves `main` up to that commit, and publishes the release with your notes as its
   description (empty sections left out, and a link to the full changelog added). If the notes are empty it warns and
   publishes a one-line placeholder.
4. On `nightly` it then resets `RELEASE_NOTES.md`, writes the next version to `VERSION` and starts a nightly build.

The workflow stops if the version is not `X.Y.Z` or the tag already exists, or if `main` has commits that `nightly` does not.

## Version numbers

- `VERSION` holds the base version for nightlies.
- The Android build number (`versionCode`) is the number of commits on the branch. It always rises, which is what lets nightlies and stable releases update each other.
- A stable build made from an older commit than the latest nightly has a lower build number. Android will not install it over that nightly, and users must uninstall first.

## Trying the site locally

```sh
cd site
npm install
cp .env.example .env     # set VITE_GITHUB_REPO=owner/repo
npm run source           # snapshots the repository for the Source pages
GH_TOKEN=... npm run discussions   # optional: fetches Discussions into public/discussions.json (or GITHUB_TOKEN=...)
npm run dev
npm run smoke            # renders the pages with sample data
```
