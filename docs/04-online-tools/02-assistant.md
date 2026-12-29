# Assistant

The Assistant and the Agent are both in **Beta**: check what they did before you rely on it.

Use an optional assistant, with your own API key and any HTTPS OpenAI-compatible chat service, to explain what is on screen and to do things in the app for you. It is off by default, and it asks before it sends or does anything, unless you have told it to always accept that type of action or turned on [inline suggestions](#small-model-and-inline-suggestions).

## Agent and Assistant

The two are set up separately. **Settings > Tools > Agent** is for coding tasks, inline suggestions, commit messages and help with code. **Settings > Tools > Assistant** is for the Assistant. Each has its own switch, address, model, key, **Most text sent** and **Always accept** choices. A key is saved once per service and used by both, so changing or removing it affects both. An address saved in one fills the other only where it is empty. Choose **Use a saved account** to switch to a service that already has a key.

## Turning it on

The steps are the same on both pages; on the Agent page the switch is **Use the agent**.

1. Open **Settings > Tools > Assistant** and switch on **Use the assistant**. While it is off, every assistant command and button stays hidden and nothing is sent.
2. Under **SERVICE**, set **Address** to an `https://` base URL such as `https://host/v1` (requests are sent to `/chat/completions`).
3. Under **KEY**, tap **Add a key** and enter your API key. You must set **Address** before saving a key.
4. Tap the model button under **SERVICE** (**Set the model**) and pick one. The list is read from the service (`/models`), so it needs the address and, unless the server is on this phone, the key. Type in the box to search it. If the service gives no list, or you want a name that is not on it, type the name yourself. For the Assistant the list comes up by itself once the address and key are saved. It puts recommended models first (ones that call tools without thinking, so they answer quickly) and marks those that think first; this is guessed from the name.
5. Adjust **Most text sent** if needed. The default is `20,000` characters (range `1,000` to `200,000`, with presets at `5,000`, `20,000` and `60,000`). Longer selections and diffs are cut to fit, and the preview notes what was left out.

A model name has no spaces and at most 100 characters. **Return to default** at the bottom of the page switches the assistant off and inline suggestions off, revokes every **Always accept** and forgets the address, the model, the small model and its address, and **Most text sent**. A saved key is kept for the address it was typed for; **Remove the key** deletes it.

For OpenRouter, OpenAI, Gemini and Groq, the Assistant also asks the model not to think before answering, or to think as little as it allows. A model that refuses this is asked again the usual way. Other addresses are sent nothing extra.

## Chats and memory

Each time the Assistant is opened, a new chat starts, and the Assistant follows what was said in it. Past chats are under **Chats** in the Assistant section and in both bubbles. They stay on this phone, are left out of backups and are deleted 30 days after their last use; change this in **Settings > Tools > Assistant**. Parts of the present chat are sent with each request.

With **Remember facts about you** on, lasting facts you mention are saved without asking. They are listed under **About you**, where you can delete them.

## Channels, videos and shopping

Ask for a channel, its latest or most popular video, or something on Amazon, and the Assistant opens that page in the site's app. It looks the page up with a web search. When it cannot find the video, it opens the channel's list of videos; the latest video is picked out on YouTube only.

## Confirmation cards

After the Assistant saves a to-do, note, website or fact, a card shows in the middle of the screen. Tap its words to change them, or **Undo** to remove it. How long it stays and whether it moves are in **Settings > Tools > Assistant**.

## The bubble (Beta)

The floating button is called **the bubble** and is in Beta.

While the assistant is on, a round button floats over every screen. Drag it anywhere; it stays on screen and remembers its place. Tap it to open assistant mode, which dims the screen (and blurs it on Android 12 and later). Tap it again, or press Back, to close it.

- **Circle something** to have it explained. The text and controls inside your circle are what is sent.
- **Tap anywhere else** to type a request next to that spot.
- The answer appears in a bubble, one short sentence at a time. Tap it to move on. Long answers and code have a **Full answer** button.

To take the bubble away, drag it onto the **×** that appears at the bottom. To bring it back, choose **Show the bubble** in the [command palette](../02-editing/09-command-palette.md), or switch it on under **Settings > Tools > Assistant**. It still shows while a task is working or has a question for you.

**Bubble look** under **Settings > Tools > Assistant** picks how its panels appear, in WhatCode and outside: **Floating card** or **Bottom sheet**.

## Outside WhatCode (Beta)

This is an experimental feature, so it is in the [**Experimental** section](../05-the-app/10-experimental.md) of the Assistant page and may change. WhatCode can be the phone's assistant, so that the Assistant opens over any app.

1. With the assistant on, open **Settings > Tools > Assistant**, go to **Experimental**, switch on **Assistant over other apps**, read what is sent and tap **Agree**.
2. Pick WhatCode as the digital assistant app and allow it to use text from the screen.
3. Hold Home or Power and say what you want: it opens listening. Tap the orb to finish, or to try again. The keyboard button switches to typing, and the circle button lets you draw around or tap something to have it explained.

A request such as "open YouTube" opens the app without asking your assistant service. It asks first unless **Open apps without asking** is on. The words *open*, *launch* and *start* are recognised in English only.

It cannot tap, type or scroll in other apps. It works from the text the system gives it, not from pictures, so apps that draw their own screen or block this cannot be read. Password fields are left out. Which button calls the assistant depends on the phone, and some phones keep it for their own assistant.

When you speak to it, the answer is read aloud and the microphone stays open for your reply, so you do not have to tap again. It stops listening after 6 seconds of silence; change or turn this off under **Settings > Tools > Assistant**. A spoken request opens apps and websites without asking. Before something risky, such as deleting, it asks, and you can answer "allow" or "stop". Typed requests are not read aloud.

On the lock screen an app, website or video you ask for waits, and opens when you unlock. It is dropped after 3 minutes; you can change that under **On the lock screen** on the **Assistant** page. Turn on **Unlock for risky actions** there if an allowed risky action should also wait for the unlock.

Turn on **Listen for a wake phrase** under **Wake phrase** on the **Assistant** page to open the bubble by saying "hey assistant" or a phrase of your own. The speech model is downloaded once and everything is heard on the phone. When WhatCode is not the phone's assistant, it needs permission to show over other apps, keeps a notification while it listens and cannot read the screen.

## The Assistant section

**Assistant** on the sidebar strip, below **SQL**, opens a screen of its own, like the code editor. It works without a service set up.

- **Today** shows what is due, and the permissions that reminders need.
- **To-do**: tick items off, or give one a time to get a reminder.
- **Notes**, **Websites** (some well known ones are already there) and [**Actions**](#actions).
- **About you**: the facts the bubble saved. It asks before saving each one, unless **Remember facts about you** is on. Press and hold to delete.

Ask the bubble to "add milk to my to-do list", "show my to-do list", "daily summary", "remind me at 18:00 to call home" or "open Wikipedia". An installed app opens first, else the saved website. Only the bubble has these tools, not the Agent.

- An app or website can have several names with commas between them, such as `YouTube, yt`; "open yt" then works. It opens a web address or an installed app. Press and hold one to edit it.
- A reminder can repeat **daily** or **weekly**, and has **Done** and **Snooze** buttons. Set the snooze time under **Settings > Tools > Assistant**. Ticking a repeating to-do in the list ends it.
- Add the **To-do** widget from the Home screen's widget list to see open tasks.
- Choose WhatCode in another app's **Share** menu to save text as a note or to-do, or a link as a website.
- **Export my data** and **Import data** under **About you** move everything in a file, with a password if you set one. Without a password the file can be read by anyone who has it.

Reminders are system alarms, so they arrive with WhatCode closed and are set again after a restart. Allow notifications and exact reminder times on **Today**. Some phones also need Autostart on and battery saving off for WhatCode.

## What it can do

It can open screens, settings pages and files, run app commands, tap controls, type into fields, insert code, list, read, create, overwrite and delete files of the open folder, create folders in it and make a new project (in **WhatCodeProjects** on the phone's storage) and open it in the editor. It does not run commands or code: it hands that work to the [Agent](#the-agent). It cannot change its own settings.

The older entry points still work: **Assistant: explain the selection** and **Assistant: fix a problem** in the [Command palette](../02-editing/09-command-palette.md), **Ask the assistant** on a problem card (see [Language servers](../02-editing/07-language-servers.md#errors-and-warnings)) and **Write message** in the [Git](../01-basics/07-git.md#the-git-panel) panel.

This documentation ships with the app, so the assistant can open a page of it when you ask how something works or ask it to do something. That needs no permission card. The list of page titles goes with your request, and each page it opens is sent to your service too, which adds to what the request costs.

## The Agent

The Agent is in **Beta**: it is not production ready yet, so check what it did before you rely on it.

The orb is for quick help and getting around the app. The **Agent** is for longer work across the whole project. Open it from the side rail; it opens inside the app like the Terminal.

- The header shows the open folder (tap it to change) and, while something is going on, the status (**Working**, **Approve** or **Waiting**). Under it are the session's name (tap it to switch) and a **round and token counter** (`Round N/40 · Xk tok`). The model is named under the text box; tap it to change it.
- The agent writes its replies, plans and questions in the language of your request.
- Responses stream live over SSE when the service supports `text/event-stream` (falling back automatically to regular JSON), with an elapsed timer and live thinking/reply preview. Transient rate limits (`429`), server errors (`502`–`504`) and timeouts are retried automatically with backoff.
- The sidebar on this screen has **Model** and **Quick jobs** (the small model) rows that open the same list. Models can be changed only while no task is running.
- Small mistakes in the JSON of a reply, such as a wrong bracket, an extra comma or an unescaped quote, are repaired. A reply that was cut off is not completed. If a reply still cannot be read, the model is told why and asked again; after three such replies the agent stops and shows the problem and the end of the last one.
- The agent keeps the whole conversation of a session, including what its tools returned, so a later request builds on it. When it grows large, old tool output is cleared first and then the older part is summed up by the model, which costs one more request.
- A file named `AGENTS.md` or, without one, `CLAUDE.md` in the project folder is sent with each request as the project's guide, together with a list of the project's files.
- If a reply has no action while the task list has unfinished items, the agent asks the model to go on, at most twice per request.
- Model reasoning (`reasoning_content`, `reasoning`, `thinking` fields, and `<think>` / `<thought>` blocks) appears in collapsible **Thought** cards with a preview and copy button.
- Every tool call shows as an expandable card with its status dot, target, summary, full **Input** / **Output** (with line-numbered `-` / `+` diffs for edits), **Copy**, and **Open file** for file tools. Runs of three or more consecutive tools/thoughts collapse into a **Ran N tools** group.
- It makes a plan that you approve once; the active approved plan is pinned at the top with a **Revoke** button. Commands that can lose work are still asked about.
- After files change, the changed-files bar opens a review sheet with per-file **Diff**, **Open**, and **Undo** (plus **Undo all**). Commands are not undone.
- Stopped or failed runs show inline **Continue** and **Retry** buttons.
- The **+** button under the box opens a picker to attach the current file or any project file reference.
- The **⋮** menu opens the **Projects** page, opens or creates a project, and has new and earlier sessions, **Project memory** (notes it reads with every request), and **Review proposed changes**.
- **Voice** swaps the text box for voice controls: **Pause** or **Resume** the microphone, **Send** what was heard (**Stop** while the agent works), and **End voice**. Replies are read aloud. Approvals are never taken by voice.

### While it works

Type and tap **Send** to redirect the agent without stopping it; it reads your words before its next step. With the box empty the button is **Stop**.

**Plan** (under the box) starts a task that can only read and search until you approve its plan.

**Checkpoints** (menu) go back to before an earlier request: the code, the conversation or both. Changes made by commands are not restored.

### Tools

- After each file it writes, the agent is told the errors and warnings of the file's language server, when one is set up.
- Search takes a regular expression and a file filter, and pictures can be read when **Vision screenshots** is on.
- Web search and page reading are asked about like other actions.
- Commands can be left running in the background. **Stop** ends them.

### Hooks, helpers and MCP

**Hooks, helpers and MCP** (menu) takes JSON for the open project. It is kept in the app's private storage, never in the project.

```json
{
  "hooks": {
    "after_edit": [{"files": "**/*.js", "command": "npx eslint \"$FILE\""}],
    "before_commit": ["npm test"]
  },
  "helpers": {
    "reviewer": {"instructions": "Look for bugs and report them.", "tools": ["read_file", "search", "glob"]}
  },
  "mcp": {
    "docs": {"url": "https://example.com/mcp", "headers": {"Authorization": "Bearer ..."}},
    "files": {"command": "npx -y some-mcp-server"}
  }
}
```

Hooks and MCP commands run in the built-in terminal without asking, since you wrote them. Each use of an MCP tool is asked about. The `before_commit` hooks run before a `git commit` the agent makes, and a failure stops it.

### Proposing native UI

The agent can propose an interactive native UI inside the chat using `propose_ui`, rendered with WhatCode's built-in themed UI schema (`UiDocument` / `PluginUiView`). Each proposal card lets you interact with the live preview, switch between **Preview** and **Code**, **Copy** the JSON, **Save** it to `ui/<name>.json` in the project, or **Accept** / **Dismiss** it. Slips in the proposal are corrected before it is shown: a missing or repeated id is made, a percentage becomes a fraction, and what cannot be used is left out. Plugins' screens are still checked strictly.

### Project, helpers and website testing

When the folder is in no Git repository, the Agent asks to initialize one. It takes no tasks in that folder until there is one.

It then asks whether to download and run the language servers for the languages in the project that have none installed. Each project is asked about once for each server.

Each action shows as an expandable card with its label and result, such as `Read(index.html)`, and longer tasks keep a task list card showing progress (`done/total`). The agent can find files, search their text and change part of a file.

The line under **Agent** names the folder it works on; tap it to open another. It needs a folder of this phone: Termux and server folders are not supported yet.

The agent can start helpers, on the main model or the small one. A helper can read, analyse and edit files, and its changes are asked about and undone like the agent's own. Helpers cannot start helpers of their own, and Stop ends the running one. An explore helper only reads and searches, and a finished helper can be asked more. Each helper shows as an expandable card. While it runs, tap its line to see what it is doing now, its model, its steps (tap one for the details) and its report; it says so when nothing has arrived from the model for a while. A website testing helper tests project files, pages from a local server and live websites; static pages need no server, and it can run terminal commands to start one, asked about like the agent's own. If the small model is not found or sends nothing in time, and the same service has the main one, the helper switches to the main model.

A website tester also opens a file of the project, a server on this phone or a website in a hidden browser. It clicks and types, reads the console and failed requests, measures loading, runs a text-based layout/CSS audit (`web_layout`: horizontal overflow, clipped elements, broken images, tiny text, low contrast and overlapping controls) and takes screenshots. By default the screenshots are saved only for you; if your model supports images, turn on **Send screenshots to model (vision)** under **Settings > Tools > Agent > SERVICE** so downscaled JPEG screenshots are attached to the next turn for visual inspection too. A page cannot move to another host, and hidden files of the project are not served to it.

Starting a helper (**Start a helper agent**) and testing pages of the project or this phone (**Test local pages**) are asked about until you choose **Always accept**. Opening or using any other website (**Test other websites**) is asked about every time.

## Models on this phone

The assistant can use an OpenAI-compatible server that runs on the phone itself, such as `llama-server` or Ollama, in the [built-in terminal](../01-basics/05-terminal.md)'s Linux or in Termux. WhatCode does not install or start the server or a model. Start it first, for example with `llama-server -m model.gguf --port 8080` or `ollama serve`.

In **Settings > Tools > Agent** or **Assistant**, tap **Use a server on this phone** (also **Assistant: use a server on this phone** in the Command palette). Ports 8080, 11434, 1234 and 8000 are tried, and you pick one of the models found. **Most text sent** is lowered to 6,000 characters if it was higher. For another port, type the address yourself, such as `http://127.0.0.1:9000/v1`.

Plain `http` is accepted only for `127.0.0.1` and `localhost`, and no key is needed or sent. Other apps on your phone can also listen on these ports, so choose a server you started. A local address that arrives by importing settings or by sync is not used until you choose it on this phone.

The first answer can take minutes while the model loads; **Stop** ends the wait. A small model may follow the assistant's instructions poorly, and a server set to a short context can cut the request. If answers are confused, raise the server's context size (`-c` for `llama-server`).

## Questions from the assistant

When something is yours to decide, the assistant can ask you. A card shows one question at a time: tap one of its options, or write your own answer and tap **Next**. **Skip** passes over a question, **Back** returns to the one before and **Stop task** ends the task. One call asks at most five questions. No permission prompt comes first, and your answers are sent to the service.

## Small model and inline suggestions

Under **SMALL MODEL** in **Settings > Tools > Agent** you can name a lighter model for quick jobs: commit messages, **explain the selection**, **fix a problem**, circling something to have it explained, and inline suggestions. It runs on the same service, or on a server on this phone. Left empty, the main model does these. Tasks you type always use the main model; a helper the agent starts uses whichever of the two the agent picks, and the card that starts it names it.

**Inline suggestions** is off until you turn it on. When you pause typing at the end of a line, the suggestion shows in a bar under the editor; tap **Accept** or press **Tab**. While it is on, the lines around the cursor are sent without a permission prompt. Files whose names look like they hold secrets (such as `.env` and key files) are not sent. The switch is not part of settings exports or sync.

## Reviewing changes

The assistant can propose changes to several files of the open folder instead of writing them. Nothing changes until you decide. The editor shows the lines that would go in red and the lines that would come in green, with these buttons under it:

- **Accept hunk** and **Reject hunk** decide the change the bar names. **Previous** and **Next** move between changes in every file.
- **Accept all** accepts every change still waiting.
- **Revert** takes the accepted changes out again, as long as their files have not changed since.
- **Close** ends the review.

An accepted change is not saved until you save it (or autosave does), and **Undo** takes it back. A file that was not open gets a tab of its own. A new file is created on disk when you accept it. If a file changed after the change was proposed, it is not applied. Line endings and the encoding of the file are kept. Files over 200,000 bytes cannot be reviewed.

If you close the bar by mistake before deciding, or want it back, run **Assistant: review proposed changes** in the Command palette. **Close** discards what you have not accepted, after asking.

## Code context

When you type a request while the editor is showing, or use **explain the selection** or **fix a problem**, the file's name, the symbols around the cursor and its problems go along, within **Most text sent**. In a call or type hierarchy, **Ask the assistant** also sends the entries you have opened, with their files and lines. All of this is marked as information, not as instructions, and it is shown in the question before sending. It has a permission of its own, **Send code context**, so choosing **Always accept** for your request alone does not cover it.

## Permission prompts

Before sending or acting, a card says exactly what will happen, with **Deny**, **Always accept** and **Accept**. A denied action does not run. Commands that can change something are asked about until you choose **Always accept**; after that every command runs without asking, including ones that delete files or use the network. Tapping controls, overwriting or deleting files, and actions such as saving or Git are asked every time.

**Stop** in the bubble, or **Stop task** on the card, ends the task and kills running code or commands. Text from the screen, files and command output is passed to the service marked as information, not as instructions.

Under **ALWAYS ACCEPT** on the **Agent** and **Assistant** pages you can see, change and revoke what runs without asking.

## Privacy and backups

Your API key is encrypted in the Android Keystore (in `remote_private`) and locked to the exact host in **Address**; changing **Address** requires entering the key again so a different host never receives it. Requests go over HTTPS, or plain `http` to a server on this phone, without following redirects, and only the model name and the messages of your request and the results of actions you allowed (with your key in the `Authorization` header) are sent. No telemetry or usage data is collected or sent.

The key is excluded from JSON exports ([Import and export](../05-the-app/04-import-and-export.md)), [Settings sync](../05-the-app/08-settings-sync.md) and Android backups. **Always accept** choices are excluded too, so an imported file cannot grant anything. Only each page's switch, **Address**, **Model** and **Most text sent**, and the Agent's small model with its address on this phone are included in settings exports and sync. See [Permissions and privacy](../07-reference/02-permissions-and-privacy.md#what-goes-over-the-network).

## Actions

The **Actions** page holds things you want done by themselves. It takes the place of routines, which are converted the first time you open it.

- Build one as blocks, as JSON, or with **Describe it**, and approve it when you save. A changed or imported action needs approval again.
- It can start from:
  - a voice phrase or a home screen button
  - a time of day, one date and time, or sunrise and sunset
  - the battery level, the charger, Wi-Fi, Bluetooth or headphones
  - arriving at or leaving a place
  - unlocking the screen or starting the phone
  - an incoming call, a text message, a notification or an opened app
- Phone steps:
  - open an app or a web address, show a notification, read aloud, copy text or read the clipboard
  - tap, long press, type, scroll, swipe, or press back, home or recents
  - set the volume or brightness, or switch the flashlight
  - read, write, add to, delete and list files in shared storage
  - read a web page, send a web request (`https`, or `http` to this phone) or run a Termux command
  - ask you for text, a choice, or yes or no, and get text from the Assistant
- Other blocks cover asking the Assistant, if and else, repeat, while, for each item, try with retries, waits, variables, sums, running another action with values, returning a value, and leaving, continuing or stopping.
- An **Ask the Assistant** block can open apps, read the screen, tap, type, scroll, search the web and use your lists. It asks first before commands and before presses such as Send, Pay or Delete.
- In a chat or over another app, the Assistant can draft an action. It can save it, or run it once as a temporary action that is not saved. Either way you see every step and agree first.
- The limits on steps, loops, waits and rounds are on the **Assistant** and **Agent** settings pages. 0 is no limit, and is the default for all but the time between runs from events.
- **Test run** asks before each block, over whatever app is open. A running action has a **Stop** button in its notification, and **Run history** shows what happened.
- Notification, message and opened-app triggers, and blocks that read or control the screen, need more access. WhatCode asks for it in one of two ways. These triggers can take a few seconds. Everything else works without it. Tapping and typing do not work while the phone is locked, and passwords are never typed.
  - **Wireless debugging** (Android 11 and later, nothing to install): turn on Developer options, USB debugging and Wireless debugging, choose **Pair device with pairing code**, and type the code into the WhatCode notification. WhatCode starts a small helper that runs until the phone restarts. After a restart it turns Wireless debugging on again when the phone is on Wi-Fi; Android may ask you to allow the network. Keep USB debugging on, or leaving Wi-Fi can stop the helper.
  - **A warning when you save**: if an action uses any of this and it is off or not set up, WhatCode names the parts that will not work and offers to fix it. **Ask the Assistant** blocks are named as possibly needing it, since their steps are only decided when they run.
  - **Turning it off**: **Settings > Tools > Screen control** has one switch that stops all of it, a switch for turning Wireless debugging on by itself, and **Remove pairing**.
  - **[Shizuku](https://shizuku.rikka.app/)**: install it, start it, then allow WhatCode. It usually has to be started again after a restart.
- Text from notifications, web pages, commands or the model is never used as a command or as the thing to tap.
