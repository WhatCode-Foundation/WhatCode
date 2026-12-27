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

- Drag branch and HEAD chips on the Git history graph ([`cb63274`](https://github.com/theforgottenmanofwild/WhatCode/commit/cb63274dc50db694b0df8f9fab24108e6adfbbe5))
- Reorder, reword, squash and drop commits visually ([`cb63274`](https://github.com/theforgottenmanofwild/WhatCode/commit/cb63274dc50db694b0df8f9fab24108e6adfbbe5))
- Write your own text for a merge conflict block ([`cb63274`](https://github.com/theforgottenmanofwild/WhatCode/commit/cb63274dc50db694b0df8f9fab24108e6adfbbe5))
- A separate small model for commit messages and other quick jobs ([`e016583`](https://github.com/theforgottenmanofwild/WhatCode/commit/e0165832c9adcd92fe5e21161b614e244cf1cb2e))
- Inline code suggestions as you type, off until you turn them on ([`e016583`](https://github.com/theforgottenmanofwild/WhatCode/commit/e0165832c9adcd92fe5e21161b614e244cf1cb2e))
- The assistant can ask you up to five questions at a time, with options to tap or your own answer ([`644cca8`](https://github.com/theforgottenmanofwild/WhatCode/commit/644cca82e3cfa960b65f55c25bfd50d469383d86))
- **New file**, **New folder** and **New project** in the code editor's sidebar ([`4cebcb6`](https://github.com/theforgottenmanofwild/WhatCode/commit/4cebcb6e52b45f383bb77fac71a3ce52f868ec4c))
- The assistant can create folders and projects, and open a new project in the editor ([`4cebcb6`](https://github.com/theforgottenmanofwild/WhatCode/commit/4cebcb6e52b45f383bb77fac71a3ce52f868ec4c))
- Your own themes, under **Settings > Appearance > Your themes** ([`6aa0656`](https://github.com/theforgottenmanofwild/WhatCode/commit/6aa0656fdb6c8ef69bd68dbb96a03c49350d137c))
- A visual theme editor with a live preview ([`6aa0656`](https://github.com/theforgottenmanofwild/WhatCode/commit/6aa0656fdb6c8ef69bd68dbb96a03c49350d137c))
- Add, import and export themes as JSON ([`6aa0656`](https://github.com/theforgottenmanofwild/WhatCode/commit/6aa0656fdb6c8ef69bd68dbb96a03c49350d137c))
- A floating assistant button on every screen ([`6c929a5`](https://github.com/theforgottenmanofwild/WhatCode/commit/6c929a5398d618dcb3a223d8b50cfa6b1458191d))
- Circle anything in the app to have it explained ([`6c929a5`](https://github.com/theforgottenmanofwild/WhatCode/commit/6c929a5398d618dcb3a223d8b50cfa6b1458191d))
- Ask the assistant to open screens, edit files or run commands ([`6c929a5`](https://github.com/theforgottenmanofwild/WhatCode/commit/6c929a5398d618dcb3a223d8b50cfa6b1458191d))
- See and revoke **Always accept** choices in the assistant settings ([`6c929a5`](https://github.com/theforgottenmanofwild/WhatCode/commit/6c929a5398d618dcb3a223d8b50cfa6b1458191d))
- The assistant can look things up in WhatCode's own help pages ([`b979fa4`](https://github.com/theforgottenmanofwild/WhatCode/commit/b979fa4c10f1f23439af704533f504a2aba56dff))
- Review the assistant's proposed file changes hunk by hunk before they happen ([`4498e7b`](https://github.com/theforgottenmanofwild/WhatCode/commit/4498e7b715a06b514f35398690f874ab9f6c3b52))
- The assistant gets the problems, symbols and hierarchy of the code you ask about, and shows them before sending ([`832fdbe`](https://github.com/theforgottenmanofwild/WhatCode/commit/832fdbe9c40c65f1dd57f548d8dd8e3d001c82ff))
- Use a model that runs on your phone with llama-server or Ollama in the assistant, with no key ([`992c362`](https://github.com/theforgottenmanofwild/WhatCode/commit/992c362aeb7f992a37a358abddae02170a67c29a))
- Dictate into the editor as prose or code, with spoken names, symbols and arrows ([`f902054`](https://github.com/theforgottenmanofwild/WhatCode/commit/f9020540bb32a40885333fb8fe64cbb271ebbb16))
- Right-click menus in the editor, the file explorer and on tabs ([`8fc4381`](https://github.com/theforgottenmanofwild/WhatCode/commit/8fc4381277661b1204217ea31bbfc456336e499e))
- Swipe with two fingers to indent, and long-press the status bar to jump to a tab or symbol ([`aaeae3d`](https://github.com/theforgottenmanofwild/WhatCode/commit/aaeae3d07d2dffb84ab144f0e5492406983845d1))
- Send the requests in `.http` and `.rest` files with a tap on **Run**, with variables from `.env` ([`e413e1f`](https://github.com/theforgottenmanofwild/WhatCode/commit/e413e1fcf79d03e8c774efd4cc8e2cf3fbc3ce80))
- Look into `.db`, `.sqlite` and `.sqlite3` files: tables, schema, rows and queries, read-only unless you turn writing on ([`7429d19`](https://github.com/theforgottenmanofwild/WhatCode/commit/7429d199193bf944b2453574fb5351f850541b03))
- Open a web preview on another device on your network with **Share on LAN** and a QR code ([`54ade7e`](https://github.com/theforgottenmanofwild/WhatCode/commit/54ade7e2e435986d6a1dd9e31283cf78a843073c))

## 🚀 Improved

- A simpler Git panel with one button to fetch, pull or push ([`68934cc`](https://github.com/theforgottenmanofwild/WhatCode/commit/68934cca590df06b656646724343cd0d4a2e0d4d))
- Git screen in three tabs, with a shorter commit menu ([`68934cc`](https://github.com/theforgottenmanofwild/WhatCode/commit/68934cca590df06b656646724343cd0d4a2e0d4d))
- The assistant waits for fewer replies, so its actions finish sooner ([`4f7eef2`](https://github.com/theforgottenmanofwild/WhatCode/commit/4f7eef2c035c2144557afed49b44fbb1377ddef6))
- Plugin themes can also set screen colors ([`6aa0656`](https://github.com/theforgottenmanofwild/WhatCode/commit/6aa0656fdb6c8ef69bd68dbb96a03c49350d137c))
- Your themes are kept in settings export and sync ([`6aa0656`](https://github.com/theforgottenmanofwild/WhatCode/commit/6aa0656fdb6c8ef69bd68dbb96a03c49350d137c))

## ⚙️ Changed

- The assistant asks with **Accept** and **Deny** instead of **Send** ([`6c929a5`](https://github.com/theforgottenmanofwild/WhatCode/commit/6c929a5398d618dcb3a223d8b50cfa6b1458191d))

## 🧩 Bug fixes

- **Browse contents** and **Extract** now work on the **Latest build** card ([`b7f5de6`](https://github.com/theforgottenmanofwild/WhatCode/commit/b7f5de6788e7ab735949c3e9f0783840a6260a0f))

## 🧹 Removed

Nothing to show here.

## 🔧 Under the hood

- Plugin SDK 0.5.0 adds theme types ([`6aa0656`](https://github.com/theforgottenmanofwild/WhatCode/commit/6aa0656fdb6c8ef69bd68dbb96a03c49350d137c))
