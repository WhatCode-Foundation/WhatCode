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

- A new app icon and logo
- The Agent is in **Beta** and not production ready yet
- **Always accept** can now be chosen for terminal commands, and website testing helpers can run commands
- **Hands-free voice** for the Agent, with replies read aloud. Voice controls take the place of the text box: **Pause**, **Resume**, **Send** (when you are done talking), **Stop** and **End voice**
- The Agent offers to **download and run the language servers** your project could use
- The Agent keeps working in the background, and several helpers can work at once, each with its own history
- A website testing helper can start while another app is in front, and a helper moves to the main model when the service does not find the small one
- The Agent is told **code errors** from language servers after it writes a file
- **Web search** and page reading, **background commands**, and regular expression search
- **Checkpoints**, **Plan** mode, and sending a message while a task runs
- **Hooks**, **MCP servers**, an explore helper, follow-ups to helpers and your own helper types
- **Pick the model from the service's list** instead of typing it, in **Settings > Tools > Assistant**, on the Agent's model badge or in its sidebar ([`f0cc3df`](https://github.com/theforgottenmanofwild/WhatCode/commit/f0cc3df))
- A **Projects** page (in the Agent **⋮** menu) to list every project in `WhatCodeProjects` with file count, size, Git badge, **Open**, **Export ZIP**, **Share**, **Copy path**, **Rename**, and **Delete**
- **Propose UI (`propose_ui`)** in the Agent: renders interactive native WhatCode UI proposals right inside the chat with Preview/Code toggle, Save, Copy, Accept and Dismiss
- **Vision screenshots** (off by default in **Settings > Tools > Assistant**) and **`web_layout`** CSS/layout audit for the web testing sub-agent
- Plugins can **read, press and draw over screens**, under a new **Change every screen** permission; two that change the same screen cannot both be on unless one names the other as a prerequisite
- Plugins can **play audio files and record the microphone** (SDK 0.7.0)
- The Agent can start **helpers** on the main or small model that read and edit files, and can **test websites** in a hidden browser with console messages, load times and screenshots ([`45cf4bb`](https://github.com/theforgottenmanofwild/WhatCode/commit/45cf4bb2fc44b6c0c2d924b5b8fb64f287125077))
- The Agent screen shows its folder; tap it to open another
- An **Agent** that plans, edits and tests across your project ([`8f960f1`](https://github.com/theforgottenmanofwild/WhatCode/commit/8f960f11f65d3b34d1ce371440529eead8a68d82))
- The assistant can add color themes, scroll lists and pages, and press and hold
- Plugins can give the assistant **skills and tools**, under a new **Teach the assistant** permission; you are asked before every run of a tool
- Plugins can play short sounds and read text aloud, under a new **Play sounds** permission (SDK 0.6.0)
- A **SQL schema editor** on the side rail, with a list and a diagram, `.sql` and SQLite files, and PostgreSQL, MySQL and MariaDB servers
- An **API tester** on the side rail for REST and GraphQL, with collections, history, environments, a schema explorer and cURL and Postman import
- A **History graph** button in the Git panel, **Edit commits** above the graph and a **⋮** on each commit ([`11b4eac`](https://github.com/theforgottenmanofwild/WhatCode/commit/11b4eace56e3fd0221f27a607b8fd9ba7ed4ffd2))
- **Pull and push** when a push is refused because the remote has newer commits ([`014fe5a`](https://github.com/theforgottenmanofwild/WhatCode/commit/014fe5ac4efe118d60e657c8a913f2b8d119b9a2))
- **Undo last commit**, and **Undo** right after editing commits ([`014fe5a`](https://github.com/theforgottenmanofwild/WhatCode/commit/014fe5ac4efe118d60e657c8a913f2b8d119b9a2))
- Use a saved SSH key for Git remotes, under **Settings > Tools > Git** ([`b9cf896`](https://github.com/theforgottenmanofwild/WhatCode/commit/b9cf896e7bc995452b7908c28c8481e5d6486dd9))
- Edit commits in folders only Termux can open ([`e87d029`](https://github.com/theforgottenmanofwild/WhatCode/commit/e87d0296f6ab848de6f5f5019c08f983643f16f6))

## 🚀 Improved

- A helper switches to the main model when the small one does not answer
- Each helper shows a live view: what it is doing, its model, its steps as a checklist and its report
- The Agent **answers in the language you write in**
- A calmer **Agent** screen with larger tap targets and a simpler start page
- Redesigned the **Agent** screen with collapsible **Thought** cards, expandable tool cards (inputs, outputs, line-numbered diffs, **Open file**, copy), grouped tool steps, live SSE streaming with elapsed timer, automatic retries on transient errors, token/round counters, a session switcher, a model picker under the text box, a **+** button to attach files, pinned approved plans with **Revoke**, per-file undo previews, **Continue** / **Retry** recovery buttons, and richer markdown rendering
- Fixed premature agent stopping caused by `<think>` tags or prose before JSON action blocks, truncated replies, and `"done": true` on edit steps
- Polished **ReviewBar** styling and modernized window inset / icon tinting APIs in `AppTheme` and `Icons`
- The assistant can now choose items in menus and lists, such as **POST** in the API tester


## ⚙️ Changed

- The Agent now **needs a Git repository** in the project and asks to initialize one before it takes tasks
- Opened the repository to outside pull requests with a standard PR template and automatic unit tests on PRs ([`f160b58`](https://github.com/theforgottenmanofwild/WhatCode/commit/f160b58b1baa303767edc55b1204c6ff2cf8bc9b))

## 🧩 Bug fixes

- The Agent no longer forgets its work between messages: the conversation is kept and summed up when it grows large, long tool results say that they were cut, and it reads `AGENTS.md`
- The Agent repairs small mistakes in a model's JSON replies instead of rejecting them ([`2557293`](https://github.com/theforgottenmanofwild/WhatCode/commit/2557293))
- **Propose UI** no longer fails over a missing id, a percentage or another slip in the layout ([`4fc22a2`](https://github.com/theforgottenmanofwild/WhatCode/commit/4fc22a2))
- Fixed an Android 15 crash in `AppTheme.applyWindow` when accessing the window insets controller before `setContentView` ([`cb390c0`](https://github.com/theforgottenmanofwild/WhatCode/commit/cb390c05e31716e8440f072429b1a9a6f8f3617f))
- Added the **vision** setting to Settings search (`SettingsRows`) so it is indexed and searchable ([`e76b4ae`](https://github.com/theforgottenmanofwild/WhatCode/commit/e76b4ae3bc5b0961e67e1422b2dde8a585392793))
- **Force push** no longer overwrites commits on the remote that you have not fetched ([`014fe5a`](https://github.com/theforgottenmanofwild/WhatCode/commit/014fe5ac4efe118d60e657c8a913f2b8d119b9a2))

## 🧹 Removed



## 🔧 Under the hood

- Extracted app UI strings into `app/src/main/res/values/strings*.xml` and added `res/xml/locales_config.xml` (`en`) in `AndroidManifest.xml` to prepare for localization ([`cb390c0`](https://github.com/theforgottenmanofwild/WhatCode/commit/cb390c05e31716e8440f072429b1a9a6f8f3617f))
- Waited for the accept thread to stop in `StaticServer.close` to fix the flaky `LanShareTest` ([`9077c0d`](https://github.com/theforgottenmanofwild/WhatCode/commit/9077c0d85c40fd5ae58f0e1d7252a1af8c4ebc40))


