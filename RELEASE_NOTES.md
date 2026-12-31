<!--
  Release notes for the next stable release. Write them by hand.

  - Add bullet points under the sections that apply, for example:
      - Added a Time Format setting (Settings > Appearance) (@name)
    Markdown works: **bold**, `code`, [links](https://example.com);
    @user, #123 and bare GitHub links become links in the app.
  - You can write a sentence or two above the first heading; it is kept as an introduction.
  - Sections you leave empty are left out of the release.
  - When the "Stable release" workflow runs, everything below becomes the GitHub release
    description, and the app shows the same text on its update screen.
  - After publishing, this file is reset to the empty template.
-->

## ✨ Newly added

- Experimental: browse and extract `.rar` files (RAR 4 and 5). Password-protected and multi-part RAR archives aren't supported yet
- Plugins can replace the app’s icons, including folder, file, assistant and notification icons and buttons drawn as symbols, on screens that are already open too. Two that replace the same icon can only both be on if one lists the other as a prerequisite ([`476b78a`](https://github.com/WhatCode-Foundation/WhatCode/commit/476b78a72508d34b872fc0fa6641fa7b60f497d7), [`3ee7bdb`](https://github.com/WhatCode-Foundation/WhatCode/commit/3ee7bdb78fe4bfb2771b149a8f40b222ee5ee46a))
- Search and replace in files now work in Termux and server folders, Find file works on servers, and new files and folders can be made in both from the sidebar ([`6ff77d4`](https://github.com/WhatCode-Foundation/WhatCode/commit/6ff77d4d55cabd2614400aa460080d8b140056c9))

## 🚀 Improved

- Terminal settings say when a restart will update the server ([`3bf75ca`](https://github.com/WhatCode-Foundation/WhatCode/commit/3bf75ca076124a580ffde7387a77da3ca6d25fbb))
- The file explorer’s list looks and picks like ZArchiver’s: bigger icons you tap to select, size on the left and date on the right, folder icons in your theme’s colors, a new top bar with in-bar search, kind chips, places with storage space, view, sort and more, and a menu that comes up from the bottom when you press and hold. **Termux files** and **Remote files** get the same search, folder icons and menus ([`63c1f5a`](https://github.com/WhatCode-Foundation/WhatCode/commit/63c1f5a7fee9c996736158f8bbbbd7fb3ebdee9f), [`0895a9b`](https://github.com/WhatCode-Foundation/WhatCode/commit/0895a9b939c2a37b79a377f9583edbcc8d11118b), [`b7245b0`](https://github.com/WhatCode-Foundation/WhatCode/commit/b7245b031582cb1bf0123b6c5e8b972061c6f6c2), [`8e177df`](https://github.com/WhatCode-Foundation/WhatCode/commit/8e177dfc8d83fb79f22eea668465b89427676559))

## ⚙️ Changed

## 🧩 Bug fixes

- Closing tabs also ends jobs left behind after `exit` ([`fc93ed6`](https://github.com/WhatCode-Foundation/WhatCode/commit/fc93ed6ba85148d9d83a28b291053e74f2f4c133), [`e351981`](https://github.com/WhatCode-Foundation/WhatCode/commit/e351981332955f8ec6f5bd8b96fc8c9a90762f06))
- **Stop** no longer leaves closing tabs’ processes running ([`fc93ed6`](https://github.com/WhatCode-Foundation/WhatCode/commit/fc93ed6ba85148d9d83a28b291053e74f2f4c133))
- Stopping agent commands also ends what they started ([`e5a4973`](https://github.com/WhatCode-Foundation/WhatCode/commit/e5a49738cd3777e4fbaebbcd454d39c70a4cca8d))
- Closing a terminal session now stops everything started in it, including `nohup` jobs, and commands run there no longer ignore the hangup signal ([`bf3bfa3`](https://github.com/WhatCode-Foundation/WhatCode/commit/bf3bfa3b7d1b003258e6387287fc9aa648f65270))

## 🧹 Removed

## 🔧 Under the hood

- The terminal server rebuilds when its sources change ([`aa6307e`](https://github.com/WhatCode-Foundation/WhatCode/commit/aa6307e379269da4d7e2bc6c5fce3a7f54811195))
- Split the agent and Termux files screens into smaller files ([`bb9b204`](https://github.com/WhatCode-Foundation/WhatCode/commit/bb9b204b82497d34b7ae7f5cb407245e8c7bb724), [`5754169`](https://github.com/WhatCode-Foundation/WhatCode/commit/57541692c613baddce165eac3315d020d4a19425))
- Plugins can use eight new icons: `copy`, `cut`, `trash`, `rename`, `info`, `share`, `compress` and `eye` (`whatcode-plugin-sdk` 0.9.0) ([`80530c0`](https://github.com/WhatCode-Foundation/WhatCode/commit/80530c0a806c9cefaacf6ac39218c301bfbe21fd))
- Moved three file error messages into string resources ([`f2a5607`](https://github.com/WhatCode-Foundation/WhatCode/commit/f2a56070f5fe5b2ade66d259d08ab8214f78ccc7))
