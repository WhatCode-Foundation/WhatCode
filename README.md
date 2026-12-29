<p align="center">
  <img src="assets/logo-round.png" alt="WhatCode logo" width="160">
</p>

<h1 align="center">WhatCode</h1>

<p align="center">
  <a href="https://github.com/WhatCode-Foundation/WhatCode/releases/latest"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/release.svg" alt="Latest release"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/releases"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/downloads.svg" alt="Downloads"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/stargazers"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/stars.svg" alt="Stars"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/forks"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/forks.svg" alt="Forks"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/watchers"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/watchers.svg" alt="Watchers"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/issues"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/issues.svg" alt="Open issues"></a>
  <a href="https://github.com/WhatCode-Foundation/WhatCode/pulls"><img src="https://raw.githubusercontent.com/WhatCode-Foundation/WhatCode/badges/pulls.svg" alt="Pull requests"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/WhatCode-Foundation/WhatCode" alt="License"></a>
  <a href="https://discord.gg/bJxwDj492x"><img src="https://img.shields.io/badge/Discord-join-5865F2?logo=discord&logoColor=white" alt="Discord"></a>
</p>

A development environment for Android: write, run and manage code on your phone. Written in Kotlin.

## Features

- Code editor with highlighting for more than 70 languages, language servers and debugging
- Built-in Alpine Linux terminal (Termux is optional)
- File explorer with archives and Trash
- Git, with a commit graph
- Plugins written in JavaScript
- API tester, SQLite viewer and SQL schema editor
- Remote files over FTP and SFTP
- AI Agent and Assistant (both **Beta**, not production ready), with your own API key
- Keep only the [tools](docs/05-the-app/11-tools.md) you use, with a short first-time setup

## Languages

- **English** (`en`)
- **Français** (`fr`)

By default WhatCode follows your device language. You can switch languages on the first screen of Setup or anytime in **Settings > Look > Language**.

## Install

[Download the APK](https://github.com/WhatCode-Foundation/WhatCode/releases/latest) (Android 8.0 or newer).

To try the newest changes early, get the [nightly build](https://github.com/WhatCode-Foundation/WhatCode/releases/tag/nightly-build). It is not tested by hand and may break.

## Links

- [Website](https://whatcode-foundation.github.io/WhatCode/) and [documentation](docs/README.md)
- [Plugins](https://whatcode-foundation.github.io/WhatCode/plugins) and [writing one](docs/06-plugins/04-writing-plugins.md)
- [Contributing](CONTRIBUTING.md) and [project structure](STRUCTURE.md)

## Build Your First Plugin

1. Make a folder holding these two files.

   `plugin.json`:

   ```json
   {
     "id": "com.example.hello",
     "name": "Hello",
     "version": "0.1.0",
     "api": 1,
     "main": "main.js",
     "activation": ["onCommand:hello.say"],
     "commands": [{ "id": "hello.say", "title": "Say hello" }],
     "permissions": [
       { "name": "ui.commands", "mode": "strict", "reason": "Adds the command Say hello" },
       { "name": "ui.panels", "mode": "strict", "reason": "Shows the greeting" }
     ]
   }
   ```

   `main.js`:

   ```js
   whatcode.commands.register("hello.say", async () => {
     await whatcode.ui.toast("Hello from my first plugin!");
   });
   ```

2. In WhatCode's file explorer, open the folder's menu, choose **Load as plugin**, then press **Install**.
3. Run **Say hello** from the command palette. Edit `main.js` and save, and the plugin reloads.

Next, read [Writing plugins](docs/06-plugins/04-writing-plugins.md) and the [plugin API](docs/06-plugins/06-plugin-api.md).

## Build
Needs JDK 17 or newer and the Android SDK (platform 35).

```sh
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # signed with a debug key unless KEYSTORE is set (see RELEASING.md)
```
Override the version with `-PversionName=1.2.3 -PversionCode=42`.
Release builds make a universal APK and one APK for each processor type. The plugin script engine is committed as
prebuilt libraries in `js-engine/prebuilt/`, so the normal build needs no C compiler; run
`scripts/build-js-engine.sh` only after changing `js-engine/`. `./gradlew test` runs the unit tests, which also
check that `plugin-sdk/whatcode.d.ts` matches the plugin API.
