# Tools

Keep only the tools you use and put them in the order you like, on one page: **Settings > Tools**.

## First-time setup

WhatCode offers setup once, including after an update. **Skip setup** leaves everything on. It has up to eight pages, and a page that does not apply to your tools is left out.

1. **Welcome**
2. **What do you use WhatCode for?** Code editor, File manager, Full IDE, Developer or Everything.
3. **Your tools**: switch tools on or off and drag to order them.
4. **Theme**
5. **Tool setup**: the terminal type, the AI service and your Git name and email.
6. **Permissions**: only those your tools need, each with **Allow** and **Not now**.
7. **Start screen**
8. **Done**

| Permission | Asked when this is on |
| --- | --- |
| All files access | File explorer or Code editor |
| Run commands in Termux | Termux files, or Terminal using Termux |
| Notifications | Terminal or Assistant |
| Exact alarms | Assistant |
| Microphone (optional) | Agent or Assistant |

Your choices and the page are saved as you go, so closing the app returns you to where you were. Nothing changes until **Finish**, except permissions and what you save on an AI service page. **Settings > Tools > Run setup again** starts with what you have now.

## Switching tools on and off

Each tool has a switch. Turning one off removes it: its buttons, menu items, command palette entries and settings pages are hidden, and it stops working in the background. Its data, downloads and keys are kept. An **Undo** row appears at the top of the page straight after.

At least one tool stays on.

A plugin can add [a screen of its own](../06-plugins/05-plugin-manifest.md#your-own-screen), which is listed with the tools and can be moved or removed.

## What else stops

WhatCode says so before removing a tool that other things depend on.

| Removing | Also stops |
| --- | --- |
| Terminal | Run, project tasks, debugging, the Agent's commands and language server installs. Git and language servers that are already installed keep working. |
| Git | The editor's Git page, change marks and Compare with HEAD |
| Assistant | Actions, reminders, the wake phrase and the floating button |
| Agent | Inline suggestions and Ask the assistant in the editor |
| Plugins | Every installed plugin |

## Opening a tool you removed

The to-do widget, pinned action buttons, the Share menu, plugin links and database files stay where they are. Using one asks whether to turn the tool on again.

## Start screen and Back

Under **Start screen**, pick the screen WhatCode opens on, or **Last used**. If you remove that screen, the first one in your order is used. A file opened from another app still opens in the editor.

**Back** closes what is open on the screen, then returns to the screen before, and leaves the app from the start screen.

With only one tool left, the arrow that opens the tool list is hidden, and **Settings** moves from the side bar to the screen’s **⋮** menu.

## Tools with their own pages

The API tester, SQL editor, Plugins, Assistant, Git, Remote files, Pull requests and CI, Database viewer and Settings list their pages in the side bar, which opens from the menu button. The arrow at its top lists your tools, and **Settings** is at the bottom. **Git** and **Pull requests and CI** work in the folder that was open last, and **Database viewer** shows the database that was open last. Switching away keeps the screen as you left it.

| Tool | Pages |
| --- | --- |
| API tester | Request, Collections, History, Environments |
| SQL editor | Tables, Diagram, SQL, Connections |
| Plugins | Installed, Find, Developer |
| Assistant | Today, Chats, To-dos, Notes, Websites, Actions, About you |
| Git | Changes, History, Branches, Remotes |
| Remote files | Connections, Files |
| Pull requests and CI | Pull requests, Checks |
| Database viewer | Tables, Data |
| Settings | Look, Tools, Runtime, Backup and About, one page for each group |

## Order and the side bar

Use the arrows beside a tool to move it in the side bar's tool list. **Code editor side bar** lists the buttons of the editor's side bar, which you can hide or move. At least one stays.
