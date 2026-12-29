# System and data SDK

This page covers every `whatcode` namespace for project files, networking, terminal commands, clipboard, Git, encrypted secrets, notifications, audio, the Assistant, plugin storage/config, app settings, commands, and logging.

## Project files (`whatcode.fs`)

Paths are relative to the open local project folder. Leading `/`, `..`, symlinks escaping the project, `.git`, and the app's plugin storage directory are refused. Termux and remote server folders return `unavailable`.

| Method | Permission | Returns | Limits |
| --- | --- | --- | --- |
| `read(path)` | `fs.read` | `string` | Valid UTF-8 only; max `1 MB` (`1,048,576` bytes) |
| `list(path?)` | `fs.read` | `FolderEntry[]` | Sorted by `name`; `.git` omitted; max `2,000` entries |
| `write(path, text)` | `fs.write` | `null` | Creates parent folders; max `900,000` chars |
| `delete(path)` | `fs.write` | `boolean` | Deletes a file, symlink (not target), or empty folder; `false` if missing |

`FolderEntry` is `{ name: string, type: "file" | "folder" | "link", size: number }` (`size` is `0` for folders and links).

## Networking (`whatcode.net`)

`whatcode.net.fetch(url, options?)` requires `net.fetch` (always strong) and only allows plain `https://` URLs with no embedded user info targeting hosts listed in `plugin.json`.

- **Options**: `{ method?: "GET" | "HEAD" | "POST" | "PUT" | "PATCH" | "DELETE", headers?: Record<string, string>, body?: string }`.
- **Answer**: `{ status: number, headers: Record<string, string>, text: string, url: string }` (response header names are lowercased; `url` is the final URL after redirects).
- **Limits**: URL max `4,000` chars, request body max `900,000` chars (`GET`/`HEAD` cannot have a body), max `30` headers (value max `4,000` chars), response body max `1 MB` (`1,048,576` bytes), max `5` redirects.
- **Security**: Every redirect target is validated against the manifest host list. When redirecting to another host or port, request headers are stripped and requests carrying a body are denied. Hop-by-hop/framing headers (`host`, `content-length`, `connection`, `transfer-encoding`, `upgrade`, `accept-encoding`, `te`, `trailer`, `expect`, and anything starting with `proxy-`) cannot be set.

## Terminal (`whatcode.terminal`)

`whatcode.terminal.run({ program, args?, cwd?, timeoutMs? })` requires `terminal.run` (always strong). It runs a single program directly without a shell and **shows the full command to the user for confirmation before every run**. One command runs at a time.

- `program`: Program name only (no path separators, cannot be `"*"`), must match the manifest scope.
- `args`: Up to `100` strings (each max `4,000` chars, no null bytes); total command line max `8,000` chars.
- `cwd`: Optional real subdirectory inside the open local project.
- `timeoutMs`: `1,000`–`600,000` ms (default `60,000`).
- **Answer**: `{ exit: number | null, output: string, truncated: boolean, timedOut: boolean }`. Combined output is capped at `64 KB` (`65,536` bytes).

## Clipboard (`whatcode.clipboard`)

Plain text only, max `200,000` characters for both reading and writing:

- `readText()` — Needs `clipboard.read` (always strong). Returns `string | null`. Only works while WhatCode is in the foreground.
- `writeText(text)` — Needs `clipboard.write`. Returns `null`.

## Git (`whatcode.git`)

Operates strictly on the repository whose root is the open local project folder.

| Method | Permission | Scope | Returns / limits |
| --- | --- | --- | --- |
| `status()` | `git.read` | — | `{ branch, upstream, ahead, behind, changes, truncated }` (max `2,000` changes) |
| `branches()` | `git.read` | — | `GitBranch[]` (max `500` branches) |
| `log(options?)` | `git.read` | — | `GitCommit[]` (`{ limit?, path? }`, default `20`, max `100`) |
| `diff(options?)` | `git.read` | — | `{ text, truncated }` (`{ path?, staged? }`, max `200,000` chars) |
| `stage(paths)` | `git.write` | `commit` | `null` (`1`–`200` project-relative paths) |
| `commit(message)` | `git.write` | `commit` | `null` (max `5,000` chars; no amend, no hook skipping) |
| `push(options?)` | `git.write` | `push` | `null` (`{ remote?, branch? }`; `branch` requires `remote`; never forced, no user credentials passed, **always confirmed**) |

## Secrets (`whatcode.secrets`)

Requires `secrets`. Values are encrypted with the device keystore and stored in `secrets.json`, excluded from backups and sync, and deleted when the plugin is removed.

- `get(key)` → `Promise<Result<string | null>>`
- `set(key, value)` → `Promise<Result<null>>`
- `delete(key)` → `Promise<Result<boolean>>`
- `keys()` → `Promise<Result<string[]>>`

Limits: max `50` secrets per plugin, key `1`–`100` chars (no control chars), value max `16,000` chars.

## Notifications (`whatcode.notifications`)

Requires `notifications.post`. Every notification displays the plugin's name.

- `post({ key?, title, text? })` → `Promise<Result<null>>` (default `key` is `"default"`, `1`–`40` chars with no spaces; `title` `1`–`80` single-line chars; `text` max `300` chars).
- `cancel(key?)` → `Promise<Result<null>>`.

Rate limit (`NotificationLimiter`): **1 notification every 5 seconds**, and **20 notifications per hour**. Exceeding the limit returns `quota_exceeded`.

## Audio (`whatcode.audio`)

| Method | Permissions | Limits / behavior |
| --- | --- | --- |
| `speak(text)` | `audio.play` | Reads `1`–`1,000` chars aloud with TTS; replaces current speech |
| `tone(name)` | `audio.play` | Plays `"success"`, `"error"`, or `"notice"` |
| `stop()` | `audio.play` | Stops what this plugin is saying, playing, or recording |
| `play(path)` | `audio.play` + `fs.read` | Plays a sound file inside the open project |
| `record(path, options?)` | `audio.record` + `fs.write` | Records microphone to `.m4a` (`maxSeconds`: `1`–`300`, default `60`). Creates the file if missing |
| `stopRecording()` | `audio.record` | Stops recording and finalizes the file |

`speak` and `tone` are rate-limited to **30 sounds per minute** (`AudioLimiter`), returning `quota_exceeded` when exceeded.

## Assistant (`whatcode.assistant`)

Requires `assistant.extend` (always strong). Limits: up to `10` tools and `10` skills while the plugin runs. Names match `[a-z0-9_]{1,30}`.

- `addTool({ name, description, args? }, handler)` — Registers a tool; the user is asked before every run. Max `8` `args`, `description` max `200` single-line chars. Arguments arrive as `Record<string, string>`; return value is converted to text and returned to the Assistant.
- `addSkill({ name, description, text })` — Registers guidance up to `8,000` chars that the Assistant loads when relevant.
- `remove(name)` — Removes both the tool and the skill with that name.

## Plugin storage (`whatcode.storage`)

Requires **no permission**. Persisted in `data.json` inside the plugin's folder and included in backups/sync.

- `get(key)` → `Promise<Result<Json>>` (`null` if missing)
- `set(key, value)` → `Promise<Result<null>>`
- `delete(key)` → `Promise<Result<boolean>>`
- `keys(prefix?)` → `Promise<Result<string[]>>` (sorted)
- `clear()` → `Promise<Result<number>>` (returns count deleted)

Limits (`PluginData`): max `1,000` keys, key `1`–`128` chars (no control chars), single value max `64 KB`, total storage max `256 KB` (keys + serialized JSON values), max JSON nesting depth `32`.

## Plugin settings (`whatcode.config`)

Requires **no permission**. Reads and writes the settings declared under `"settings"` in `plugin.json`:

- `get(key)` → `Promise<Result<ConfigValue>>` (returns `not_declared` if undeclared)
- `all()` → `Promise<Result<ConfigValues>>`
- `set(key, value)` → `Promise<Result<null>>`
- `onChange(handler)` — Synchronous callback receiving all current `ConfigValues` when the user edits a setting.

## App settings (`whatcode.settings`)

Reads and updates backup-eligible app settings (never passwords, tokens, or keys). Restricted to sections listed in the permission's scope (or `"app"` for all).

- `list()` — Needs `settings.read`. Returns `{ [section]: { [key]: value } }` containing only non-default values.
- `get(section, key)` — Needs `settings.read`. Returns `ConfigValue | null`.
- `set(section, key, value)` — Needs `settings.write` (always strong). Pass `null` to reset to default.

All 20 `SettingsSection` values verified against `SettingsBackup.SECTIONS` and `whatcode.d.ts`:

`appearance`, `editor`, `tweaks`, `autosave`, `large_files`, `keys`, `explorer_view`, `explorer`, `explorer_apk`, `snippets`, `lsp`, `remote_dev`, `remote`, `terminal`, `updates`, `hosting`, `assistant`, `settings_sync`, `git`, `themes`.

## Commands (`whatcode.commands`) and logging (`whatcode.log`)

- `whatcode.commands.register(id, handler)` — Needs `ui.commands`. `id` must be listed in `plugin.json` (otherwise resolves with `not_declared`).
- `whatcode.log` — Mirrors `console` with `debug`, `info`, `warn`, and `error` (no permission required, writes to the plugin's log screen).
