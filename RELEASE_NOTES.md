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
- Say “hey assistant”, or your own phrase, to open the Assistant Bubble, also with the screen off; it is heard on the phone after a one-time model download
- Apps asked for on the lock screen open after you unlock, and risky actions can be set to wait for the unlock
- A card with Undo and tap to edit shows after the Assistant saves a to-do, note or fact, with an option to turn its animation off
- Ask the Assistant to open a channel or its latest or most popular video on YouTube, Facebook or Instagram, or to search Amazon
- The Assistant follows the conversation, keeps past chats for 30 days (you can change this) and can remember facts about you without asking
- The Assistant asks OpenRouter, OpenAI, Gemini and Groq models to answer without thinking first, or with as little as they allow
- After you speak to the Assistant Bubble outside WhatCode, it reads the answer aloud, keeps listening for your reply and takes a spoken yes or no when it asks first



## 🚀 Improved

- The Assistant asks you to pick its model, and lists quick models that do not think first as recommended


## ⚙️ Changed

- The Agent and the Assistant now have separate settings. An address or key saved in one fills the other only where it is empty
- Every settings page now ends with an Experimental section, and Assistant Bubble outside WhatCode moved from the Experimental page, which is gone, to Settings > Tools > Assistant


## 🧩 Bug fixes



## 🧹 Removed



## 🔧 Under the hood

- Import and export, Assistant data and API request imports no longer accept `file:` addresses or the app's own private files from a file picker

