# Manifest and permissions

Every plugin is described by a `plugin.json` file at its root folder. WhatCode reads and validates the manifest before running any plugin code.

## Manifest structure

The parser (`PluginManifestFile` in `app/src/main/kotlin/com/whatcode/plugins/PluginManifest.kt`) accepts files up to `64 KB` (`65,536` characters), strips a leading UTF-8 BOM if present, rejects unknown permission names, and ignores unknown top-level keys for forward compatibility.

### Required fields

| Field | Type | Rules |
| --- | --- | --- |
| `id` | `string` | Required, max `80` chars. Lowercase dot-separated words matching `[a-z][a-z0-9]*(\.[a-z0-9][a-z0-9-]*)+`. Also used as the plugin's folder name. |
| `name` | `string` | Required, max `60` chars. Single line (no control or bidi override characters). |
| `version` | `string` | Required, max `40` chars. Matches `\d{1,9}\.\d{1,9}\.\d{1,9}(-[0-9A-Za-z.-]{1,30})?`. |
| `api` | `number` | Required integer. Must be `1` (the current API version). Higher values are rejected until WhatCode is updated. |
| `main` | `string` | Required, max `200` chars. Relative path inside the plugin ending in `.js` or `.mjs`. No `..`, backslashes, or leading `/`. |
| `activation` | `string[]` | Required, `1`–`50` entries. See [Activation events](#activation-events). |

### Optional fields

| Field | Type | Default | Rules |
| --- | --- | --- | --- |
| `description` | `string` | `""` | Max `500` chars, single line. |
| `author` | `string` | `""` | Max `80` chars, single line. |
| `tags` | `string[]` | `[]` | Max `10` entries, lowercased, matching `[A-Za-z0-9][A-Za-z0-9._+#-]{0,39}`. |
| `commands` | `object[]` | `[]` | Max `100` entries. Each has `{ id, title }`. Requires the `ui.commands` permission. |
| `permissions` | `object[]` | `[]` | Max `40` entries, no duplicates. See [All 33 permissions](#all-33-permissions). |
| `settings` | `object[]` | `[]` | Max `50` entries. See [Settings declarations](#settings-declarations). |
| `contributes` | `object` | none | Declares `themes`, `snippets`, `tasks`, and `servers`. Each requires its matching permission. |
| `screen` | `object` | none | Adds a plugin screen to the app's tool list (`{ title, pages }`). Requires `ui.panels`. |
| `setup` | `object` | none | Post-install settings page (`{ title, settings }`). Every key must exist in `settings`. |
| `alters` | `string[]` | `["*"]` if `ui.screens` | Up to `20` screen names (lowercase letters or `"*"`). Requires `ui.screens`. Used for conflict detection. |
| `prerequisites` | `string[]` | `[]` | Up to `20` valid plugin IDs allowed to alter the same screens without conflict warnings. |
| `autoUpdate` | `boolean` | `true` | Whether the plugin opts into automatic updates. |
| `source` | `object` | `{ kind: "release" }` | `{ kind: "release" }` or `{ kind: "build", build: "<command>" }` (max `500` chars). |

### Example `plugin.json`

This is the starter manifest from `plugin-sdk/template/plugin.json`:

```json
{
  "id": "com.example.plugin-template",
  "name": "Plugin Template",
  "version": "0.1.0",
  "api": 1,
  "main": "main.js",
  "description": "A plugin to start from: a command, saves followed in the editor, a panel, storage and a setting.",
  "author": "Your name",
  "tags": ["template"],
  "activation": ["onStartup"],
  "commands": [
    { "id": "template.hello", "title": "Template: say hello" }
  ],
  "permissions": [
    { "name": "ui.commands", "mode": "strict", "reason": "Adds the command Template: say hello to the command palette" },
    { "name": "ui.panels", "mode": "strict", "reason": "Shows the panel with the count of saves" },
    { "name": "editor.events", "scope": "active", "mode": "slack", "reason": "Counts the files you save. Switched off, the count stays where it is" },
    { "name": "editor.read", "scope": "active", "mode": "slack", "reason": "Says the name of the file you are editing. Switched off, the greeting has no file name" }
  ],
  "settings": [
    { "key": "greeting", "type": "text", "title": "Greeting", "description": "The first word of what the command writes to the log.", "maxLength": 40, "default": "Hello" }
  ],
  "screen": { "title": "Template", "pages": [ { "id": "count", "title": "Count" }, { "id": "about", "title": "About" } ] },
  "setup": { "title": "Choose a greeting", "settings": ["greeting"] },
  "autoUpdate": true,
  "source": { "kind": "release" }
}
```

## Activation events

A plugin stays unloaded until one of its `activation` entries matches:

| Entry | Description |
| --- | --- |
| `onStartup` | Loads as soon as WhatCode starts (or when the plugin is enabled). |
| `onCommand:<id>` | Loads when command `<id>` is chosen. `<id>` must be listed in `commands`. |
| `onLanguage:<id>` | Loads when a file of language `<id>` is opened (lowercased). |
| `onFilePattern:<glob>` | Loads when a matching file is opened. Max `100` chars; cannot start with `/` or contain `..`. |
| `onEvent:<name>` | Loads when an editor event fires. `<name>` must be one of the 14 `EditorEventName` values, and the manifest must declare `editor.events`. |

## Commands, screens, and setup

- **`commands`**: Each entry has `id` (max `64` chars, `[A-Za-z0-9][A-Za-z0-9._-]{0,63}`, unique) and `title` (max `80` chars). Declaring commands requires `ui.commands`.
- **`screen`**: Adds an entry named `plugin:<id>` to the app's tool list. Requires `ui.panels`. Contains `title` (max `30` chars) and `pages` (`1`–`8` unique objects of `{ id, title }`, where `id` matches `[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}` and `title` is max `30` chars). Call `whatcode.ui.setScreen({ id, title, body })` for each page ID.
- **`setup`**: Offers a setup page after install and when setup is re-run. Contains `title` (max `60` chars) and `settings` (non-empty list of keys declared in `settings`).

## Settings declarations

Settings declared in `plugin.json` are automatically rendered on the plugin's settings page and read/written through `whatcode.config`. Max `50` settings per plugin; keys match `[A-Za-z][A-Za-z0-9_.-]{0,39}` and are unique.

| `type` | Additional fields | Default if omitted |
| --- | --- | --- |
| `boolean` | — | `false` |
| `number` | `min`, `max` (integers within `±1,000,000,000`) | `0` clamped to `[min, max]` |
| `text` | `maxLength` (`1`–`500`, default `200`) | `""` |
| `choice` | `options` (`1`–`30` strings or `{ value, label }`, unique values max `60` chars, labels max `80` chars) | First option's `value` |

Every setting also accepts `title` (required, max `80` chars) and `description` (optional, max `300` chars).

## Contributions (`contributes`)

Static data contributions work even when the plugin's JavaScript is not running:

| Key | Required permission | Cap |
| --- | --- | --- |
| `icons` | `ui.theme` | `200` icons; see the plugin manifest page |
| `themes` | `ui.theme` | `50` themes (increased from `10` in SDK `0.4.0`) |
| `snippets` | `config.snippets` | `200` snippets |
| `tasks` | `config.tasks` | Same rules as `whatcode.tasks.json` |
| `servers` | `config.lsp` | `10` language servers (each: `id`, `name`, `languages`, `command` up to `20` words, optional `rootMarkers` up to `10`, `looseFiles`, `description`) |

See [Themes and testing SDK](./06-themes-and-testing-sdk.md) for the full `themes` schema.

## Permission objects

Each entry in `permissions` has:

- `name` — One of the 33 names in [All 33 permissions](#all-33-permissions).
- `mode` — `"strict"` (plugin cannot run without it) or `"slack"` (user can switch it off while the plugin keeps running).
- `reason` — Required plain-text explanation shown in the review screen (max `200` chars).
- `scope` — Required for `LIST` permissions; optional for `CHOICE` (defaults to the first/narrowest choice) and `SECTIONS` (defaults to `"app"`); forbidden for `NONE`.
- `risky` — Optional boolean (`false` by default). When `true`, forces first-use approval just like a strong permission.

A permission is considered **strong** if it is always strong, its chosen scope is in `strongChoices`, or its `LIST` scope contains `"*"`. Strong permissions show a prominent warning and require approval again on first use.

## All 33 permissions

Verified against `PermissionCatalog.ALL` in `app/src/main/kotlin/com/whatcode/plugins/PluginPermissions.kt`:

| Permission | Scope kind | Valid scope / default | Strong when | Purpose |
| --- | --- | --- | --- | --- |
| `editor.read` | `CHOICE` | `"active"` (default), `"open"` | `"open"` | Read text and selection of active or all open files |
| `editor.edit` | `CHOICE` | `"active"` (default), `"open"` | `"open"` | Edit text and set selection of active or all open files |
| `editor.events` | `CHOICE` | `"active"` (default), `"open"` | `"open"` | Subscribe to the 14 editor events |
| `editor.intercept` | `NONE` | — | Always | Register `file.save` and `text.edit` before-hooks |
| `editor.navigate` | `NONE` | — | Never | Open project files, go to line, and save active file |
| `editor.decorate` | `CHOICE` | `"active"` (default), `"open"` | Never | Draw highlights, gutter marks, and inline notes |
| `editor.complete` | `LIST` | Languages (e.g. `python`) or `"*"` | `"*"` | Provide `completion.request` and `hover.request` |
| `fs.read` | `CHOICE` | `"project"` (default) | Never | Read files and list folders in the open project |
| `fs.write` | `CHOICE` | `"project"` (default) | Never | Write and delete files/empty folders in the open project |
| `terminal.run` | `LIST` | Program names (no path) or `"*"` | Always | Run programs in terminal (user confirms every run) |
| `net.fetch` | `LIST` | Hosts (`api.example.com`, `*.example.com`) or `"*"` | Always | Make HTTPS requests to listed hosts |
| `clipboard.read` | `NONE` | — | Always | Read plain text from clipboard while app is in front |
| `clipboard.write` | `NONE` | — | Never | Copy plain text to the clipboard |
| `git.read` | `NONE` | — | Never | Read Git status, branches, log, and diff |
| `git.write` | `CHOICE` | `"commit"` (default), `"push"` | Always | Stage and commit; `"push"` allows pushing (always confirmed) |
| `secrets` | `NONE` | — | Never | Store encrypted plugin-private secrets on device |
| `notifications.post` | `NONE` | — | Never | Post and cancel notifications under the plugin's name |
| `audio.play` | `NONE` | — | Never | Play tones, speak text, stop audio, play project audio (with `fs.read`) |
| `audio.record` | `NONE` | — | Always | Record microphone to `.m4a` file (with `fs.write`) |
| `ui.screens` | `NONE` | — | Always | Read, press, type, and draw overlays on app screens |
| `assistant.extend` | `NONE` | — | Always | Add tools and skills to the Assistant |
| `ui.commands` | `NONE` | — | Never | Register commands listed in `plugin.json` |
| `ui.panels` | `NONE` | — | Never | Show sidebar panels, app-drawn screens, and dialogs |
| `ui.webview` | `NONE` | — | Always | Show sandboxed HTML pages in a screen (with `ui.panels`) |
| `ui.keys` | `NONE` | — | Never | Add buttons to the key row above the keyboard |
| `ui.status` | `NONE` | — | Never | Add items to the status bar |
| `ui.theme` | `NONE` | — | Never | Contribute themes via `contributes.themes` |
| `settings.read` | `SECTIONS` | `"app"` (default) or list of `SettingsSection` | Never | Read app settings |
| `settings.write` | `SECTIONS` | `"app"` (default) or list of `SettingsSection` | Always | Change app settings |
| `config.snippets` | `NONE` | — | Never | Contribute snippets via `contributes.snippets` |
| `config.tasks` | `NONE` | — | Always | Contribute tasks via `contributes.tasks` |
| `config.lsp` | `NONE` | — | Always | Contribute language servers via `contributes.servers` |
| `app.override` | `NONE` | — | Always | Register `command.run` hook to cancel or redirect commands |

`LIST` scopes allow up to `20` entries.

## Checking permissions at runtime

Use `whatcode.permissions.has(name)` to check whether a permission is currently in force (declared, plugin enabled, and its slack switch turned on):

```js
if (whatcode.permissions.has("editor.events")) {
  await whatcode.editor.on("file.saved", onSave);
}
```

Note that `has()` returns a plain `boolean` synchronously and does **not** return a `Result`. A risky permission may return `true` from `has()` yet still prompt the user for first-use approval when you call an API that requires it.

## Lifecycle and permission changes

- When a plugin is disabled, stopped, or removed, all of its panels, screens, keys, status items, decorations, and screen overlays are cleared automatically.
- When a slack permission is switched off at runtime, `prelude.js` receives an updated permission list, `whatcode.permissions.has()` updates immediately, and surfaces requiring that permission are removed.
- Plugins that declare `terminal.run` or `settings.write` are flagged as `runsPrograms` and are excluded from settings sync imports.
