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

- **First-time setup**: pick what you use WhatCode for, then your tools, theme, permissions and start screen. You can skip it ([`cbf24ac`](https://github.com/WhatCode-Foundation/WhatCode/commit/cbf24ac5258e5a18c2959a3e11965f2dc1f4391b))
- **Settings > Tools** switches tools off and on, orders them and arranges the code editor’s side bar. A removed tool stops its background work and keeps its data ([`65f048f`](https://github.com/WhatCode-Foundation/WhatCode/commit/65f048f2e1acf9e6e943b91e50225e7d201b16e2))
- Choose the screen WhatCode opens on, and **Back** returns through the screens you visited ([`626c1ee`](https://github.com/WhatCode-Foundation/WhatCode/commit/626c1eec3304b8fe3adcaf4df4125698dd70e54f))
- **Plugin SDK 0.8.0**: plugins can add their own screen to the tool list, see which tools are on and offer a setup page ([`363519c`](https://github.com/WhatCode-Foundation/WhatCode/commit/363519c24cadfbb64e225c899daefcb19ebd997b))
- **Actions** in the Assistant section: build things that run by themselves as blocks, JSON or a description in words, start from templates, test them step by step and share them ([`40a5337`](https://github.com/WhatCode-Foundation/WhatCode/commit/40a5337a2980e3018213804a38d41fbb355a2a2b))
- Actions can start from a phrase, button, time, date, sunrise or sunset, place, call, message or phone event, and use files, web requests, sums, loops and questions to you ([`1357d0a`](https://github.com/WhatCode-Foundation/WhatCode/commit/1357d0a8b44099790a7c64ad6f1a6bccb6fe862c))
- The Assistant can draft an action, then save it or run it once, and you can set limits on runs ([`f45e6cc`](https://github.com/WhatCode-Foundation/WhatCode/commit/f45e6cc7d0ed14d004f15ad804450ad0c322e1be))
- Saving an action that needs screen control warns you when it is off or not set up ([`688c438`](https://github.com/WhatCode-Foundation/WhatCode/commit/688c4383288baed37fe3e75115746ed2bd431e9a))
- **Read aloud** on Assistant messages ([`8503e1e`](https://github.com/WhatCode-Foundation/WhatCode/commit/8503e1e85901d8d7ab946311368eecc6e52cb5f9))
- Actions can tap and read the screen, and start from notifications, messages and opened apps, after pairing with Android’s **Wireless debugging** (Android 11 and later, nothing to install) or with Shizuku ([`3ecce70`](https://github.com/WhatCode-Foundation/WhatCode/commit/3ecce70dfb207c4a5349f5dedb1e1388da84d751))
- A **Screen control** page (Settings > Tools) shows how it stands and turns it all off with one switch ([`b486468`](https://github.com/WhatCode-Foundation/WhatCode/commit/b486468e6e2f229117470f262b808aa69e1bd846))
- The Assistant can send a screenshot when an app shares no text, if you switch that on ([`febd59b`](https://github.com/WhatCode-Foundation/WhatCode/commit/febd59b7d1ec2f6d8c7e7deac26ec4286f5c2654))
- **Quick setup** for OpenRouter, OpenAI, Gemini and Groq: pick one, paste your key and choose a model ([`7e2369f`](https://github.com/WhatCode-Foundation/WhatCode/commit/7e2369ffa2179e8c49a0f94661b52d280ff03e9b))
- Say “hey assistant”, or your own phrase, to open the **Assistant**, also with the screen off; it is heard on the phone after a one-time model download ([`f2726d6`](https://github.com/WhatCode-Foundation/WhatCode/commit/f2726d6d63538c402044c703bb46ae57107523d2))
- Apps asked for on the lock screen open after you unlock, and risky actions can be set to wait for the unlock ([`14af903`](https://github.com/WhatCode-Foundation/WhatCode/commit/14af9034ffebb88c8a707b78864f77de35271b77))
- A card with Undo and tap to edit shows after the Assistant saves a to-do, note or fact, with an option to turn its animation off ([`1b951a6`](https://github.com/WhatCode-Foundation/WhatCode/commit/1b951a6fffecb17dfa42c28ea7990b4115759f63))
- Ask the Assistant to open a channel or its latest or most popular video on YouTube, Facebook or Instagram, or to search Amazon ([`f7eee5d`](https://github.com/WhatCode-Foundation/WhatCode/commit/f7eee5d9cc75c2ce983e1be68b71939fd4e74661))
- The Assistant follows the conversation, keeps past chats for 30 days (you can change this) and can remember facts about you without asking ([`b8b0856`](https://github.com/WhatCode-Foundation/WhatCode/commit/b8b0856615665382273fb34c5b27b420ab7a3d4d))
- The Assistant asks OpenRouter, OpenAI, Gemini and Groq models to answer without thinking first, or with as little as they allow ([`9e087ab`](https://github.com/WhatCode-Foundation/WhatCode/commit/9e087ab3508ddac438d738401942c99d80553b58))
- After you speak to the **Assistant** outside WhatCode, it reads the answer aloud, keeps listening for your reply and takes a spoken yes or no when it asks first ([`4eaa6a2`](https://github.com/WhatCode-Foundation/WhatCode/commit/4eaa6a229776d216d1c7d67833c6561dc41e0c13))



## 🚀 Improved

- Downloads and installs show a clear progress bar, with how much has arrived where the size is known
- The Assistant asks you to pick its model, and lists quick models that do not think first as recommended ([`7a1f299`](https://github.com/WhatCode-Foundation/WhatCode/commit/7a1f2999c507dcb5ca70070f035297bd2427e76b))


## ⚙️ Changed

- The **Agent** and the **Assistant** are marked as Beta wherever they are named as features
- The Assistant, API tester, SQL editor and Plugins screens list their pages in a side bar, with your tools one tap away ([`60f94f6`](https://github.com/WhatCode-Foundation/WhatCode/commit/60f94f6e98ca61ce79831f717a5585e427872c55))
- Git, Remote files, Pull requests and CI, Database viewer and Settings use the same side bar ([`8263d67`](https://github.com/WhatCode-Foundation/WhatCode/commit/8263d672a76f2aa2ef05260c625e0931481e96f0))
- Routines are now actions, and are converted the first time you open the Actions tab
- Tapping the bubble inside WhatCode opens the same panel as over other apps
- One key per AI service now serves both the Agent and the Assistant, and either can use a saved account ([`515e4ac`](https://github.com/WhatCode-Foundation/WhatCode/commit/515e4ac72d6435abf6b60e0266b260e0c65ad0e1))
- The **Assistant** asks for actions through your model’s tool calling where it has it ([`5eaccf9`](https://github.com/WhatCode-Foundation/WhatCode/commit/5eaccf9d2b2aad0306099328b988d76bd4017942))
- The nightly download moved to the `nightly-build` tag. Install the next nightly by hand once; updates work again after that ([`a72a58a`](https://github.com/WhatCode-Foundation/WhatCode/commit/a72a58ac0af75a6d1c608d44ae66edebbfd88828))
- Assistant settings are split into Voice, Model, Chats and Privacy pages, with drop-down lists ([`b20bbc6`](https://github.com/WhatCode-Foundation/WhatCode/commit/b20bbc6f9d748e528e923adde695f30dbd622433))
- The whole Assistant is now marked as Beta, not only its bubble ([`6450a5a`](https://github.com/WhatCode-Foundation/WhatCode/commit/6450a5a2b147b0da8b38c0db937503767fd99230))
- The Agent and the Assistant now have separate settings. Each has its own address and model ([`48e2ffc`](https://github.com/WhatCode-Foundation/WhatCode/commit/48e2ffc8bac974f1b45050d335119deb4cafaf6f))
- Every settings page except the main one now ends with an Experimental section, and **Assistant** outside WhatCode moved from the Experimental page, which is gone, to Settings > Tools > Assistant ([`6b29ff4`](https://github.com/WhatCode-Foundation/WhatCode/commit/6b29ff4a0d82bc5f84838d9741916e1b68fa74fc))


## 🧩 Bug fixes

- The wake phrase speech model download carries on where it stopped when the connection drops
- The **Assistant** says why it cannot read the screen, and no longer fills the chat with the same message ([`918ca52`](https://github.com/WhatCode-Foundation/WhatCode/commit/918ca52df269311410ab006de2d8f55984c6872b))
- Circling something with the **Assistant** outside WhatCode no longer crashes the app ([`50df944`](https://github.com/WhatCode-Foundation/WhatCode/commit/50df944324f06951adc629f2c2b0abbad28ed7ca))



## 🧹 Removed



## 🔧 Under the hood

- Import and export, Assistant data and API request imports no longer accept `file:` addresses or the app's own private files from a file picker ([`d5396df`](https://github.com/WhatCode-Foundation/WhatCode/commit/d5396df5a4f0bfcc9b2ce6b128ba5da0d4e81f3d))
- The side bar’s tool list in the main window and in tool screens is now built by the same code, and each tool’s name, icon and screen are set in one place ([`0751cbf`](https://github.com/WhatCode-Foundation/WhatCode/commit/0751cbf356edde4a379168d8459fd664581416ef))
