# Editor and hooks SDK

The `whatcode.editor` namespace reads, edits, navigates, decorates, and observes open files. The `whatcode.hooks` namespace lets plugins intercept actions before they happen or provide completion and hover results.

## Common editor types

Offsets in the editor API count **UTF-16 code units**, matching JavaScript string indices. Lines and columns are **1-based**.

```ts
interface FileRef {
  id: number;
  name: string;
  path: string | null;
  language: string;
}

interface FileOptions {
  /** Open file id. Accessing a file other than the active one needs scope "open". */
  file?: number;
  /** Call fails with "stale" if the text changed since this version. */
  version?: number;
}
```

| Type | Fields |
| --- | --- |
| `ActiveFile` | `id`, `version`, `name`, `path: string \| null`, `language`, `text: string`, `modified`, `length` |
| `OpenFile` | Extends `FileRef` with `modified: boolean`, `readOnly: boolean`, `active: boolean` |
| `TextOfFile` | `file: FileRef`, `text: string`, `version: number`, `length: number` |
| `Selection` | `file: FileRef`, `anchor`, `head`, `start`, `end`, `line`, `column`, `version`, `text: string \| null` |
| `TextEdit` | `start: number`, `end?: number` (defaults to `start` for insertion), `text: string` |
| `EditDone` | `version: number`, `length: number` |

> **Runtime note:** In `PluginApp.kt`, `ActiveFile.text` is nullable (`null` when a file exceeds `2,000,000` characters). In `whatcode.d.ts`, `ActiveFile.text` is currently typed as `string`. Guard with `if (file.value.text !== null)` when working with very large files.

## `whatcode.editor` methods

All methods return `Promise<Result<...>>`.

| Method | Permission | Scope | Returns | Notes |
| --- | --- | --- | --- | --- |
| `getActiveFile()` | `editor.read` | `active` | `ActiveFile` | Active file with text (up to `2,000,000` chars) |
| `getOpenFiles()` | `editor.read` | `open` | `OpenFile[]` | Lists all open tabs |
| `getText(options?)` | `editor.read` | `active` / `open` | `TextOfFile` | Fails with `unavailable` if file exceeds `2,000,000` chars |
| `getSelection(options?)` | `editor.read` | `active` / `open` | `Selection` | `text` is `null` if selection exceeds `200,000` chars |
| `setSelection(start, end?, options?)` | `editor.edit` | `active` / `open` | `null` | `end` defaults to `start`; cursor moves to `end` |
| `edit(edits, options?)` | `editor.edit` | `active` / `open` | `EditDone` | Applied as one undo step; touching edits are merged, overlapping edits fail |
| `replaceSelection(text, options?)` | `editor.edit` | `active` / `open` | `EditDone` | Fails with `read_only` on read-only files |
| `open(path, options?)` | `editor.navigate` | — | `null` | `path` relative to open project; optional `{ line, column }` from `1` |
| `goToLine(line, column?)` | `editor.navigate` | — | `null` | Moves cursor in active file (`line`/`column` from `1`, max `100,000,000`) |
| `save()` | `editor.navigate` | — | `null` | Triggers a normal save; `file.save` hooks run first |
| `decorate(key, marks, options?)` | `editor.decorate` | `active` / `open` | `null` | Replaces any previous marks under `key` |
| `undecorate(key?, options?)` | `editor.decorate` | `active` / `open` | `null` | Removes marks under `key`, or all plugin marks on the file if omitted |
| `on(name, listener)` | `editor.events` | `active` / `open` | `null` | Subscribe at top level so activation events are not missed |
| `off(name, listener?)` | `editor.events` | — | `null` | Removes one listener, or all listeners for `name` if omitted |

### Editor limits

Verified against `EditorCalls`, `DecorateCalls`, `PluginDecorations`, and `ActiveFile`:

- **Max file text handed to plugin**: `2,000,000` characters (`ActiveFile.MAX_CHARS`).
- **Max edits per `edit()` call**: `1,000` (`MAX_EDITS`).
- **Max inserted characters per `edit()` call**: `2,000,000` (`MAX_INSERT_CHARS`).
- **Max selection text returned**: `200,000` characters (`MAX_SELECTION_CHARS`).
- **Max `text.changed` event text**: `100,000` characters (`EditorEvent.MAX_CHANGE_CHARS`); longer changes send `text: null`.
- **Decorations per file per plugin**: max `20` keys (`MAX_KEYS`), key length `1`–`40` chars with no spaces.
- **Decoration items per kind per key**: max `500` (`MAX_ITEMS`) for each of `highlights`, `gutter`, and `notes`.
- **Decoration note length**: max `160` characters (`MAX_NOTE`).

## Decorations

Decorations attach highlights, gutter marks, and inline end-of-line notes to a file. Offsets automatically shift as the user edits the text.

```ts
type DecorationKind = "info" | "success" | "warning" | "error" | "accent";

interface Decorations {
  highlights?: { start: number; end: number; kind?: DecorationKind }[];
  gutter?: { line: number; kind?: DecorationKind }[];
  notes?: { line: number; text: string; kind?: DecorationKind }[];
}
```

## Editor events (`EditorEventMap`)

All 14 events require `editor.events`. Every payload extends `EditorEventBase`: `{ name, file: FileRef, active: boolean }`.

| Event | Extra payload fields |
| --- | --- |
| `file.opened` | — |
| `file.closed` | — |
| `file.activated` | — |
| `file.saved` | — |
| `file.renamed` | `from: { name: string; path: string \| null }` |
| `text.changed` | `version`, optional `start`, `removed`, `added`, `text?: string \| null`, `by?: string \| null`, `reloaded?: true` |
| `cursor.moved` | `offset`, `line`, `column` |
| `selection.changed` | `anchor`, `head`, `start`, `end` |
| `view.scrolled` | `firstLine`, `lastLine` |
| `editor.focused` | — |
| `editor.blurred` | — |
| `folds.changed` | `folded: number` |
| `bookmarks.changed` | `lines: number[]` (1-based) |
| `breakpoints.changed` | `lines: number[]` (1-based) |

When the whole file is reloaded from disk, `text.changed` sets `reloaded: true` and omits `start`, `removed`, `added`, and `text`.

## `whatcode.hooks` API

Hooks let a plugin participate in editor actions or answer editor requests:

- `whatcode.hooks.on(name, handler)` → `Promise<Result<null>>`
- `whatcode.hooks.off(name)` → `Promise<Result<null>>`

### All 5 hooks (`HookEventMap` and `HookAnswers`)

| Hook | Permission | Event payload | Allowed return value |
| --- | --- | --- | --- |
| `file.save` | `editor.intercept` | `{ file, active, version, length, reason: "manual" \| "autosave", text? }` | `{ cancel: true, reason? }` or `{ edits: TextEdit[] }` or `void` |
| `text.edit` | `editor.intercept` | `{ file, active, version, length, kind: EditKind, edits: HookEdit[] \| null }` | `{ cancel: true, reason? }` or `{ edits: TextEdit[] }` or `void` |
| `command.run` | `app.override` | `{ command, title }` | `{ cancel: true, reason? }` or `{ command: string }` or `void` |
| `completion.request` | `editor.complete` | `{ file, version, offset, line, column, prefix, trigger: string \| null, lineText? }` | `{ items: CompletionItem[] }` or `void` |
| `hover.request` | `editor.complete` | `{ file, version, offset, line, column, word, lineText? }` | `{ text: string, title?: string }` or `void` |

`EditKind` is `"paste" | "cut" | "replaceAll" | "textTool"`. For `text.edit`, `edits` is `null` when multiple cursors are active; in that case (and for `"cut"`), the hook can only cancel, not rewrite edits.

Returning `{ edits }` from `file.save` or `text.edit` additionally requires `editor.edit` for that file. Event `text` and `lineText` fields are included only when the plugin holds `editor.read` for that file.

### Completion items

```ts
type CompletionKind =
  | "text" | "method" | "function" | "constructor" | "field"
  | "variable" | "class" | "interface" | "module" | "property"
  | "keyword" | "snippet" | "constant" | "struct" | "enum" | "type";

interface CompletionItem {
  label: string;
  insert?: string; // defaults to label
  detail?: string;
  kind?: CompletionKind;
}
```

### Hook deadlines and limits

Verified against `HookChain` and `Providers` (`ProviderChain.kt`):

| Rule | Limit |
| --- | --- |
| Before-hook deadline (`file.save`, `text.edit`, `command.run`) | `1000` ms per plugin (sequential chain; late or failed plugins are skipped) |
| Provider deadline (`completion.request`, `hover.request`) | `800` ms per plugin (asked in parallel; all timely answers merged) |
| Max `file.save` `text` included | `500,000` chars |
| Max cancel `reason` / redirect `command` | `200` chars |
| Max `completion.request` items per plugin | `50` items (`label` ≤ `100`, `insert` ≤ `2000`, `detail` ≤ `100` chars) |
| Max `hover.request` response | `text` ≤ `4000` chars, `title` ≤ `80` chars |
| Max `lineText` included | `4000` chars |
