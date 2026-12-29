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

- Added the **Crimson Obsidian** theme (**Settings > Appearance**)
- Added French translations for the app's strings ([`6fc88ef`](https://github.com/WhatCode-Foundation/WhatCode/commit/6fc88ef79ffa2f13be4d501013ee63b48ee8f33e))
- Added **Language** page in **Settings > Look** ([`6fc88ef`](https://github.com/WhatCode-Foundation/WhatCode/commit/6fc88ef79ffa2f13be4d501013ee63b48ee8f33e))
- Added language picker to the first screen of Setup ([`6fc88ef`](https://github.com/WhatCode-Foundation/WhatCode/commit/6fc88ef79ffa2f13be4d501013ee63b48ee8f33e))
- Added a **Plugin SDK** documentation section ([`6fc88ef`](https://github.com/WhatCode-Foundation/WhatCode/commit/6fc88ef79ffa2f13be4d501013ee63b48ee8f33e))
- **Copy and move between the phone, Termux and servers**: choose **Copy** or **Move** in the file explorer, **Termux files** or **Remote files**, open a folder on any of them and tap **Paste here**. A move deletes the original only after everything has arrived
- **Copy** and **Move** in Remote files
- Pull to refresh in **Termux files** and **Remote files**

## 🚀 Improved

- Moved 297 more user-facing strings into XML resources ([`6fc88ef`](https://github.com/WhatCode-Foundation/WhatCode/commit/6fc88ef79ffa2f13be4d501013ee63b48ee8f33e))
- Fixed eight documentation inaccuracies against the code ([`6fc88ef`](https://github.com/WhatCode-Foundation/WhatCode/commit/6fc88ef79ffa2f13be4d501013ee63b48ee8f33e))
- Pull to refresh now shows a round indicator that follows your finger and spins while the folder is read

## ⚙️ Changed

Nothing to show here.

## 🧩 Bug fixes

- Zip bombs that unpack to less than a gigabyte are now caught
- Highly compressible files can be extracted: an archive that looks like a zip bomb now offers **Extract anyway**
- The new folder is removed when an archive is refused

## 🧹 Removed

- RAR archives can no longer be opened: the library that read them is not free software

## 🔧 Under the hood

- The terminal server, the plugin script engine and proot are now built from source with the app
- Used the `nightly-build` tag in the website smoke test ([`8060f9e`](https://github.com/WhatCode-Foundation/WhatCode/commit/8060f9e27f5227e21f0441c1628aff18273410c7))


