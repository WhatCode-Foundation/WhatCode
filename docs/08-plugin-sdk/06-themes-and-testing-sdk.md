# Themes and testing SDK

This page documents the `Theme` and `ThemeFile` schemas shared by `contributes.themes` and WhatCode's **Your themes** import/export format, along with type checking, `PluginSdkTypesTest`, local testing, and error troubleshooting.

## Theme schema

Themes are declared under `contributes.themes` in `plugin.json` (requires `ui.theme`, up to `50` themes) or imported as a `ThemeFile` (`{ "themes": [...] }`).

```ts
type HexColor = string; // #RRGGBB

interface Theme {
  id: string;
  name: string;
  accent?: HexColor | { light?: HexColor; dark?: HexColor };
  /** Always split by light/dark. */
  colors?: { light?: ThemeColors; dark?: ThemeColors };
  syntax?: SyntaxColors | { light?: SyntaxColors; dark?: SyntaxColors };
}

interface ThemeFile {
  themes: Theme[];
}
```

### Validation rules

Verified against `ContributesFile.themes` in `app/src/main/kotlin/com/whatcode/plugins/PluginContributes.kt`:

- `id`: required, unique, max `40` chars matching `[A-Za-z0-9][A-Za-z0-9_.-]{0,39}`.
- `name`: required, single line, max `40` chars.
- Every color must be a 6-digit hex string matching `#[0-9A-Fa-f]{6}` (no alpha channel or shorthand `#RGB`).
- At least one color must be present across `accent`, `colors`, or `syntax`.
- `accent` and `syntax` accept either a single value (applied to both light and dark) or a `{ light, dark }` object.
- `colors` **must always** be split into `light` and `dark` objects—a flat object is rejected because light backgrounds do not work on dark themes.

### Screen color names (`ThemeColorName`)

All 12 keys:

`background`, `surface`, `raised`, `rail`, `editor`, `code`, `key`, `keyPressed`, `outline`, `text`, `muted`, `status`.

### Syntax role names (`SyntaxRoleName`)

All 11 keys:

`keyword`, `control`, `type`, `function`, `constant`, `property`, `string`, `number`, `comment`, `regex`, `selector`.

### Example theme file

```json
{
  "themes": [
    {
      "id": "ocean",
      "name": "Ocean",
      "accent": { "light": "#176EB5", "dark": "#65B2F7" },
      "colors": {
        "light": { "background": "#F4F8FC", "editor": "#FFFFFF" },
        "dark": { "background": "#0E1726", "editor": "#111B2E" }
      },
      "syntax": {
        "light": { "keyword": "#176EB5", "string": "#1E7F4F", "comment": "#66788A" },
        "dark": { "keyword": "#65B2F7", "string": "#7FD69F", "comment": "#7F93AA" }
      }
    }
  ]
}
```

## Type checking with `whatcode.d.ts`

With the starter `jsconfig.json` in your plugin folder, TypeScript checks your plain JavaScript files using JSDoc annotations:

```sh
npx tsc --project jsconfig.json
```

Keep `"lib": ["ES2020"]` without `"dom"` so accidental references to `window`, `document`, `fetch`, or `process` are flagged immediately.

## How `PluginSdkTypesTest` guards the SDK

In the WhatCode repository, `app/src/test/kotlin/com/whatcode/plugins/sdk/PluginSdkTypesTest.kt` keeps `plugin-sdk/whatcode.d.ts` synchronized with both `app/src/main/assets/plugins/prelude.js` and the Kotlin runtime. It asserts that:

- `PermissionName` matches `PermissionCatalog.ALL`.
- `ErrorCode` matches every static field on `ApiError`.
- `EditorEventMap` matches `EditorEvent.NAMES` and `PluginManifestFile.EVENTS`.
- `HookEventMap` and `HookAnswers` match `Hook.values()`.
- `IconName` matches `UiParser.ICONS`.
- `Tone`, `TextStyle`, and `ButtonKind` match the Kotlin enums.
- `UiNode` matches `UiParser.TYPES`.
- `ThemeColorName` and `SyntaxRoleName` match `ThemeColor` and `SyntaxRole`.
- `SettingsSection` matches `SettingsBackup.SECTIONS`.
- `whatcode.api`, `Api`, every namespace object, `ConsoleApi`, and the global timer functions match `prelude.js` both statically and when executed in the native JS engine.

Any change to the plugin API fails this unit test until `whatcode.d.ts` is updated to match.

## Testing a plugin locally

1. Copy `plugin-sdk/template/` into a folder on your device (or use **Load as plugin** in the WhatCode file explorer to start from the template).
2. Edit `plugin.json` to give your plugin a unique `id`, declare only the permissions it needs, and list its commands and settings.
3. Implement your logic in `main.js`. Keep `console.log` / `whatcode.log` calls descriptive while testing.
4. Load the folder as a plugin, review the permissions screen, and open the plugin's log screen to inspect runtime logs and errors.
5. Test with slack permissions switched **off** to verify your plugin degrades gracefully when optional permissions are denied.

## Troubleshooting `ErrorCode` results

| Error code | Typical cause | Fix |
| --- | --- | --- |
| `permission_denied` | Permission missing from `plugin.json`, slack switch off, first-use prompt declined, or scope too narrow (e.g., `"active"` instead of `"open"`, or unlisted host/section) | Declare the permission and narrowest valid scope, check `whatcode.permissions.has()`, and handle denial cleanly |
| `invalid_argument` | Wrong type, out-of-range offset/line, invalid color/ID format, overlapping edits, flat `colors` object, or call payload > `1 MB` | Validate inputs against the documented limits before calling the API |
| `not_declared` | `commands.register()` or `config.get()/set()` called with an ID/key not listed in `plugin.json` | Add the command or setting to `plugin.json` |
| `unavailable` | No active file, non-UTF-8 file, Termux/server folder, app not in front for `clipboard.readText`, or file larger than `1 MB` (`fs.read`) / `2 MB` (`editor.getText`) | Guard for missing resources and show a helpful message or fallback UI |
| `stale` | The file changed between reading `version` and calling `edit()` / `decorate()` | Re-read the file text and version and retry |
| `read_only` | Attempting to edit a file opened read-only | Check `OpenFile.readOnly` or handle `read_only` gracefully |
| `quota_exceeded` | Storage > `256 KB` / `1,000` keys, secrets > `50` keys, decorations > `20` keys per file, notification rate > `1/5s` or `20/hr`, or audio > `30/min` | Prune old keys, batch updates, or throttle calls |
| `unknown_method` | Calling a method added in a newer app version | Confirm `whatcode.api` and the target WhatCode version |
| `internal` | Unexpected error inside the app | Inspect the plugin log and report the failing call and arguments |
