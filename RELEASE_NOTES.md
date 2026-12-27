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

- The assistant can now choose items in menus and lists, such as **POST** in the API tester


## ⚙️ Changed



## 🧩 Bug fixes

- **Force push** no longer overwrites commits on the remote that you have not fetched ([`014fe5a`](https://github.com/theforgottenmanofwild/WhatCode/commit/014fe5ac4efe118d60e657c8a913f2b8d119b9a2))

## 🧹 Removed



## 🔧 Under the hood


