# Tools

Keep only the tools you use and put them in the order you like, on one page: **Settings > Tools**.

## Switching tools on and off

Each tool has a switch. Turning one off removes it: its buttons, menu items, command palette entries and settings pages are hidden, and it stops working in the background. Its data, downloads and keys are kept. An **Undo** row appears at the top of the page straight after.

At least one tool stays on.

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

With only one tool left, the arrow that opens the tool list is hidden.

## Tools with their own pages

The API tester, SQL editor, Plugins, Assistant, Git, Remote files, Pull requests and CI, Database viewer and Settings list their pages in the side bar, which opens from the menu button. The arrow at its top lists your tools, and **Settings** is at the bottom. **Git** and **Pull requests and CI** work in the folder that was open last, and **Database viewer** shows the database that was open last. Switching away keeps the screen as you left it.

| Tool | Pages |
| --- | --- |
| API tester | Request, Collections, History, Environments |
| SQL editor | Tables, Diagram, SQL, Connections |
| Plugins | Installed, Find, Developer |
| Assistant | Today, Chats, To-dos, Notes, Apps and websites, Actions, About you |
| Git | Changes, History, Branches, Remotes, More |
| Remote files | Connections, Files |
| Pull requests and CI | Pull requests, Checks |
| Database viewer | Tables, Data |
| Settings | Look, Tools, Runtime, Backup and About, one page for each group |

## Order and the side bar

Use the arrows beside a tool to move it in the side bar's tool list. **Code editor side bar** lists the buttons of the editor's side bar, which you can hide or move. At least one stays.
