# UI, screens, and tools SDK

Plugins build native UI declaratively with `whatcode.ui` so WhatCode renders every control using the user's theme and icons. Plugins with `ui.webview` can also host sandboxed HTML pages, plugins with `ui.screens` can inspect or overlay app screens via `whatcode.screens`, and `whatcode.tools` reports the tool list.

## `whatcode.ui` methods

| Method | Permission | Purpose |
| --- | --- | --- |
| `setPanel(spec)` | `ui.panels` | Creates or replaces a sidebar panel (`{ id, title, icon?, body }`) |
| `removePanel(id)` | `ui.panels` | Removes a sidebar panel |
| `setScreen(spec)` | `ui.panels` (and `ui.webview` for `page`) | Creates or replaces a screen (`{ id, title, body }` or `{ id, title, page }`) |
| `removeScreen(id)` | `ui.panels` | Removes a screen |
| `openScreen(id)` | `ui.panels` | Opens a screen previously created with `setScreen` |
| `postToPage(id, data?)` | `ui.panels` + `ui.webview` | Sends JSON data to an open HTML page screen |
| `setKey(spec)` | `ui.keys` | Adds a button to the key row above the keyboard (`{ id, label?, icon?, description, action? }`) |
| `removeKey(id)` | `ui.keys` | Removes a key row button |
| `setStatus(spec)` | `ui.status` | Adds a status bar item (`{ id, text, tooltip?, tone?, action?, priority? }`) |
| `removeStatus(id)` | `ui.status` | Removes a status bar item |
| `toast(text)` | `ui.panels` | Shows a short toast message (max `200` chars) |
| `confirm(message, title?)` | `ui.panels` | Shows a confirmation dialog; resolves to `boolean` |
| `prompt(title, options?)` | `ui.panels` | Shows a text input dialog (`{ value?, hint? }`); resolves to `string \| null` |
| `pick(title, items)` | `ui.panels` | Shows a list picker (`string[]`); resolves to `string \| null` |
| `onAction(handler)` | — | Synchronous registration for UI action callbacks; replaces any previous handler |
| `onPageMessage(handler)` | — | Synchronous registration for messages from webview pages; replaces any previous handler |

### Surface and dialog limits

Verified against `PluginSurfaces`, `UiParser`, `DialogCalls`, and `WebPagePolicy`:

- **Max surfaces per plugin**: `8` panels, `8` screens, `12` keys, `8` status items.
- **Key label / status text**: key `label` max `6` chars (`description` max `80`); status `text` max `40` chars (`tooltip` max `120`, `priority` integer `-100` to `100`).
- **Dialogs**: `toast` max `200` chars, `title` max `100` chars, `message` max `2,000` chars, `prompt` value max `10,000` chars, `pick` `1`–`200` items (each max `200` chars). One dialog per plugin is open at a time.
- **UI document limits**: max `400` total nodes (`list` items and `tree` nodes count toward this), max nesting depth `10`, max `tree` depth `8`, max `text` `4,000` chars, max `label` `120` chars, max `list` items or total `tree` nodes `300`, max `choice` options `60`, max `gap` `32`, max `spacer` `96`, max `input` `lines` `12`.
- **Identifiers**: `id` and `action` names match `[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}`.

## `UiNode` types

A `UiNode` can be a plain `string` (rendered as body text) or an object with one of these 14 `type` values:

| `type` | Fields |
| --- | --- |
| `column` | `children?: UiNode[]`, `gap?: number` (default `8`, `0`–`32`) |
| `row` | `children?: UiNode[]`, `gap?: number` (default `8`, `0`–`32`) |
| `card` | `children?: UiNode[]`, `gap?: number` (default `6`, `0`–`32`) |
| `text` | `text: string`, `style?: TextStyle`, `tone?: Tone` |
| `icon` | `icon: IconName`, `tone?: Tone`, `label?: string` |
| `button` | `label: string`, `action: string`, `icon?: IconName`, `kind?: ButtonKind`, `enabled?: boolean` |
| `input` | `id: string`, `label?: string`, `value?: string`, `hint?: string`, `lines?: number`, `action?: string` |
| `switch` | `id: string`, `label: string`, `value?: boolean`, `action?: string` |
| `choice` | `id: string`, `label?: string`, `options: Array<string \| { value, label }>`, `value?: string`, `action?: string` |
| `list` | `items: Array<{ id?: string, title: string, subtitle?: string, icon?: IconName, action?: string }>` |
| `tree` | `nodes: UiTreeNode[]` (each: `{ id?, title, subtitle?, icon?, action?, expanded?, children? }`) |
| `progress` | `value?: number` (`0`–`1`, omit for indeterminate), `label?: string` |
| `divider` | — |
| `spacer` | `size?: number` (default `12`, `0`–`96`) |

In a `tree`, nodes with children and no `action` toggle expand/collapse when tapped; nodes with an `action` send the action when tapped while the arrow toggles expand/collapse.

### Visual enums

Plugins never pass raw colors for UI nodes; WhatCode maps these enums to the active theme:

- **`Tone`**: `"default" | "muted" | "accent" | "danger" | "success"`
- **`TextStyle`**: `"body" | "title" | "heading" | "caption" | "code"`
- **`ButtonKind`**: `"normal" | "primary" | "danger"`

### `IconName` values

All 57 icon names verified against `UiParser.ICONS` and `whatcode.d.ts`:

`spark`, `previous`, `next`, `close`, `settings`, `replace`, `replace_all`, `up`, `down`, `tab`, `find`, `undo`, `redo`, `save`, `move_up`, `move_down`, `copy_down`, `delete_line`, `match`, `expand`, `wrap_tag`, `menu`, `files`, `folder`, `file`, `code`, `terminal`, `run`, `git`, `commands`, `plugins`, `api`, `schema`, `plus`, `view_detailed`, `view_compact`, `view_grid`, `hidden`, `sort_name`, `sort_size`, `sort_date`, `sort_desc`, `more_vert`, `back`, `chevron_right`, `chevron_down`, `bookmark`, `bookmark_next`, `bookmark_previous`, `copy`, `cut`, `trash`, `rename`, `info`, `share`, `compress`, `eye`.

## Handling UI actions

```ts
interface UiAction {
  action: string;
  kind: "panel" | "screen" | "key" | "status";
  source: string;
  item: string | null;
  values: { [fieldId: string]: string | boolean };
}
```

When a user taps a button, list item, tree node, key, or status item—or presses Done in an input—`onAction` receives the current `values` of every `input`, `choice`, and `switch` on that surface.

## Webview pages

A screen with `{ id, title, page: "ui/main.html" }` runs an `.html` file inside the plugin in a sandboxed web view at `https://plugin.whatcode.invalid/<pluginId>/<path>`:

- Requires both `ui.panels` and `ui.webview`.
- Strict CSP blocks all network access (`connect-src 'none'`, `frame-src 'none'`, `object-src 'none'`, `form-action 'none'`). Only the plugin's own static assets (max `4 MB` per file) and `data:` URIs for images/fonts/media are allowed.
- Inside the page, WhatCode injects `window.whatcode` with `send(data)` and `onMessage(fn)`. Messages are limited to `64 KB` (`65,536` characters) serialized JSON.
- On the plugin side, use `whatcode.ui.postToPage(screenId, data)` and `whatcode.ui.onPageMessage(({ screen, data }) => ...)`.
- `RTCPeerConnection` and `webkitRTCPeerConnection` are shadowed out.

## `whatcode.screens` API

Requires `ui.screens` (always strong). Settings, plugin, account, and update screens cannot be reached.

| Method | Signature | Notes |
| --- | --- | --- |
| `read()` | `Promise<Result<{ screen: string; elements: { number: number; role: string; label: string }[] }>>` | Reads the current foreground screen name and interactive elements |
| `press(number)` | `Promise<Result<null>>` | Presses an element returned by `read()` |
| `type(number, text)` | `Promise<Result<null>>` | Types up to `10,000` characters into a text field returned by `read()` |
| `set(spec)` | `Promise<Result<null>>` | Draws `{ id, screen?, place?: "top" \| "bottom" \| "cover", body: UiNode }`. `screen` defaults to `"*"` and must be covered by `alters` in `plugin.json`. `place` defaults to `"bottom"`. Actions arrive in `ui.onAction`. |
| `remove(id)` | `Promise<Result<null>>` | Removes an overlay drawn by `set()` |

## `whatcode.tools` API

Added in SDK `0.8.0`. Needs no permission.

```ts
interface ToolState {
  id: string; // built-in tool (e.g. "editor", "git") or "plugin:<pluginId>"
  on: boolean;
}
```

- `whatcode.tools.list()` → `Promise<Result<ToolState[]>>` — Returns all tools and plugin screens in the user's configured order.
- `whatcode.tools.onChange(fn)` — Calls `fn(tools)` whenever a tool is toggled or reordered; replaces any previous listener.
