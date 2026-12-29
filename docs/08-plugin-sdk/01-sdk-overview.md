# SDK overview

The `whatcode-plugin-sdk` package provides TypeScript definitions (`whatcode.d.ts`), a starter template, and API documentation for building WhatCode plugins targeting API version 1.

## Package contents

The SDK lives in `plugin-sdk/` and is published on npm as `whatcode-plugin-sdk` (currently version `0.8.0`, MIT licensed). It describes the API version `1` runtime rather than the app's release number.

| Path | Purpose |
| --- | --- |
| `whatcode.d.ts` | Complete TypeScript declarations for `whatcode`, `console`, timer globals, manifest theme types, and the `WhatCode` namespace |
| `template/plugin.json` | Starter manifest with commands, strict and slack permissions, settings, a tool `screen`, and a `setup` page |
| `template/main.js` | Starter script showing storage, commands, `file.saved` events, panels, screens, and permission-aware fallbacks |
| `template/jsconfig.json` | Type-checking config with `checkJs`, `strictNullChecks`, and no DOM library |
| `CHANGELOG.md` | History of SDK additions from `0.1.0` through `0.8.0` |
| `package.json` | npm package metadata (`types: "whatcode.d.ts"`) |

## Setting up type checking

Install the SDK as a development dependency in your plugin folder:

```sh
npm install --save-dev whatcode-plugin-sdk
```

Reference the definitions at the top of your main script (or include `whatcode.d.ts` in `jsconfig.json`):

```js
/// <reference types="whatcode-plugin-sdk" />
```

If you copy `whatcode.d.ts` directly beside `main.js` (as the template does), use a path reference instead:

```js
/// <reference path="whatcode.d.ts" />
```

Configure `jsconfig.json` (or `tsconfig.json`) **without** the `"dom"` library so your editor does not suggest browser APIs that do not exist in the plugin sandbox. The starter template uses:

```json
{
  "compilerOptions": {
    "checkJs": true,
    "strictNullChecks": true,
    "target": "ES2020",
    "lib": ["ES2020"],
    "noEmit": true
  },
  "include": ["*.js", "whatcode.d.ts", "../whatcode.d.ts"]
}
```

## Sandbox environment

Every plugin runs inside an isolated JavaScript context initialized by `app/src/main/assets/plugins/prelude.js`. There is **no DOM**, **no Node.js**, and **no global `fetch`**. The only bridge out of the sandbox is the frozen global `whatcode` object.

### Runtime limits

Each plugin is bounded by `PluginLimits` so a misbehaving script cannot slow down or crash WhatCode:

| Limit | Default | Allowed range | Presets |
| --- | --- | --- | --- |
| Turn time (`timeMs`) | `2000` ms | `50`–`60000` ms | `500`, `2000`, `10000` |
| Memory (`memoryMb`) | `32` MB | `4`–`256` MB | `16`, `32`, `64`, `128` |
| API calls/second (`callsPerSecond`) | `100` | `1`–`2000` | `20`, `100`, `500` |
| JS stack (`stackBytes`) | `512` KB | Configurable in Settings > Tools > Plugins | — |

Going over a limit stops the plugin. In addition, `prelude.js` enforces these per-turn protocol limits:

- **API call payload**: at most `1,048,576` characters (`1 MB`) serialized JSON; larger calls resolve with `invalid_argument`.
- **Log messages per turn**: at most `500` entries; extra entries are dropped and summarized with a warning.
- **Log message length**: truncated after `4000` characters with `… (cut)`.
- **Active timers**: at most `200` concurrent timers; adding more throws a `RangeError`.
- **Minimum timer delay**: `10` ms (smaller values are clamped up).

## API version and plugin metadata

The root `whatcode` object is frozen after initialization and exposes:

- `whatcode.api` — Always `1` (literal type `1`), matching `PluginManifestFile.API` in the app.
- `whatcode.plugin` — Frozen `PluginInfo` object populated from `plugin.json`:

```ts
interface PluginInfo {
  readonly id: string;
  readonly name: string;
  readonly version: string;
}
```

## Globals

Aside from standard JavaScript built-ins, `prelude.js` defines these non-writable, non-configurable globals:

| Global | Signature / behavior |
| --- | --- |
| `whatcode` | Frozen `WhatCode.Api` object containing all plugin namespaces |
| `console` | Frozen `ConsoleApi` with `log`, `info`, `debug`, `warn`, `error` (writes to the plugin log screen; `console.log` logs at level `info`) |
| `setTimeout(handler, delay?, ...args)` | Schedules a one-shot timer (minimum `10` ms); returns numeric timer id |
| `setInterval(handler, delay?, ...args)` | Schedules a repeating timer (minimum `10` ms); returns numeric timer id |
| `clearTimeout(id)` | Cancels a timer created by `setTimeout` |
| `clearInterval(id)` | Cancels a timer created by `setInterval` |
| `queueMicrotask(callback)` | Queues a microtask via `Promise.resolve().then(callback)` if not already present |

The `whatcode` object exposes all 20 API namespaces: `permissions`, `commands`, `editor`, `hooks`, `ui`, `fs`, `net`, `terminal`, `clipboard`, `git`, `secrets`, `notifications`, `audio`, `screens`, `assistant`, `storage`, `config`, `tools`, `settings`, and `log`. All namespaces except `audio`, `screens`, and `assistant` are explicitly frozen by `prelude.js` (and `whatcode` itself is frozen on `init`).

## The `Result<T>` contract

Every asynchronous call on `whatcode` returns a `Promise` that **resolves and never rejects** to a discriminated union:

```ts
type Result<T> =
  | { ok: true; value: T }
  | { ok: false; error: Failure };

interface Failure {
  code: ErrorCode;
  message: string;
  permission?: PermissionName;
}
```

Check `result.ok` before reading `result.value`. When a missing, switched-off, unapproved, or out-of-scope permission blocks a call, it resolves with `{ ok: false, error: { code: "permission_denied", permission, message } }` instead of throwing.

### Error codes

All 9 `ErrorCode` values verified against `ApiError` in `app/src/main/kotlin/com/whatcode/plugins/api/ApiResult.kt`:

| Code | Meaning |
| --- | --- |
| `permission_denied` | The permission is not declared, is switched off, was not approved, or its scope is too narrow. `error.permission` names the missing permission. |
| `invalid_argument` | A required argument is missing, malformed, out of range, or the serialized payload exceeds 1 MB. |
| `not_declared` | The requested command or setting key is not declared in `plugin.json`. |
| `unavailable` | The requested resource is not available right now (for example, no open file, non-UTF-8 file, Termux/server folder, or app not in front for clipboard read). |
| `stale` | The open file changed since the `version` supplied in `FileOptions`. |
| `read_only` | The target file is open read-only and cannot be edited. |
| `quota_exceeded` | Storage, secrets, decorations, notifications, or audio rate limit was exceeded. |
| `unknown_method` | The app does not implement a call with that name. |
| `internal` | An unexpected failure occurred inside the app while handling the call. |

## Related pages

- [Manifest and permissions](./02-manifest-and-permissions.md)
- [Editor and hooks SDK](./03-editor-and-hooks-sdk.md)
- [UI, screens, and tools SDK](./04-ui-screens-and-tools-sdk.md)
- [System and data SDK](./05-system-and-data-sdk.md)
- [Themes and testing SDK](./06-themes-and-testing-sdk.md)
- [Writing plugins](../06-plugins/04-writing-plugins.md)
