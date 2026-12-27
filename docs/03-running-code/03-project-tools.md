# Project tools

The sidebar's **Run and terminal** panel gathers what you do with a project in one place: run it, open the terminal, run custom project tasks and use the tools the project offers, such as installing its packages, building and testing.

## Opening the panel

In the editor, tap the three-bar button at the top left, then the terminal icon in the strip on the left edge, under **Search in files**.

## What is in it

**Run**

- **Run** runs the open file, as the [Run button](./01-run.md) does. The line under it shows what that is: the remembered or suggested command, **Open in the web view** for a page, or **Show the preview** for Markdown.
- **Change the run command** shows the command box again, as a long press on Run does.

**Terminal**

- **Open the terminal panel** shows the terminal under the editor.
- **Open the terminal screen** shows the terminal full screen.
- **New terminal tab** opens a tab in the open file's folder.

When the terminal is off, these rows are replaced by a note and **Settings**.

**Tasks**

Shown when a folder on the phone's storage is open in the sidebar. It lists the custom tasks defined in `whatcode.tasks.json`, **Output of ...** for finished background tasks, **Problems from tasks** when tasks reported errors or warnings, and **Create a tasks file** (or **Edit tasks** once the file exists). See [Project tasks](./04-project-tasks.md).

**Project tools**

The tools that the open file's project offers. Tapping one runs it once in the terminal, in the project's folder. Nothing is remembered and the run command does not change.

| Project | Tools |
| --- | --- |
| Node | Install packages (`npm install`, or pnpm, yarn or bun), and the project's `build`, `test`, `lint` and `preview` (**Preview the build**) scripts |
| Go | Build (`go build ./...`), Test (`go test ./...`), Vet, Tidy modules |
| Rust | Build, Test, Check, Format (`cargo build`, `cargo test`, `cargo check`, `cargo fmt`) |
| Python | Install requirements (`pip install -r requirements.txt`) or Install the project (`pip install -e .`), and Test (`python3 -m pytest`) when there is a `tests` or `test` folder or `pytest.ini` |
| Django | Migrate, Test |
| Gradle | Build, Test, Clean, and Build the debug app (`assembleDebug`) for Android apps |
| Maven | Build (`mvn package`), Test, Clean |
| CMake | Configure (`cmake -B build`), Build (`cmake --build build`) |
| Make | Build (`make`), and Test and Clean when the Makefile has them |

The panel works these out each time it opens, so a script you just added to `package.json` shows the next time. [How the project is found](./01-run.md#how-the-project-is-found) explains which folder is the project.

## Anything else

Everything the panel does not offer is done in the terminal, using the tools of your active terminal backend (Built-in Alpine Linux by default, or Termux if selected). A few examples:

| To do this | Type |
| --- | --- |
| Install a language or tool | `apk add nodejs npm` (or `pkg install nodejs` on Termux; see [Installing languages](./06-installing-languages.md)) |
| Add a package to a Node project | `npm install express` |
| Start a new Vite app | `npm create vite@latest` |
| Start a new Go module | `go mod init example.com/app` |
| Make and use a Python virtual environment | `python3 -m venv .venv && . .venv/bin/activate` |
| Work with git | `git status`, `git pull`, `git commit -am "Message"` |
| Find a file or text | `find . -name "*.kt"`, `grep -rn "TODO" .` |
| See what is running | `htop` (after `apk add htop` or `pkg install htop`) |

The Run tab is the terminal like any other: when a run ends, type there to carry on. To step through Python or Node.js code with breakpoints instead, see [Debugging](./05-debugging.md).

## HTTP requests in .http and .rest files
A file ending in `.http` or `.rest` gets a **Run** word over each request. Tap it, or put the cursor in the request and run **Send the request at the cursor** from the command palette. The answer (status, headers, time and body) opens in a panel under the editor, where **Cancel** stops a request and **Copy** copies the body.

```
@name list
GET https://{{host}}/items
Accept: application/json

### Make one
POST https://{{host}}/items
Content-Type: application/json
Authorization: Bearer {{token}}

{"name": "a"}
```

- **GET**, **POST**, **PUT**, **PATCH** and **DELETE** are supported, and `###` separates requests.
- A request with the header `X-REQUEST-TYPE: GraphQL` is sent as GraphQL: its body is the query, and a JSON object after the last blank line holds the variables. To build requests on a screen, use the [API tester](../04-online-tools/03-api-tester.md).
- `{{name}}` is filled from `.env` and `http-client.env.json` in the file's folder and the folders above it, up to the open folder. With several environments, tap the environment's name in the panel to choose one.
- A request has 30 seconds, and the first 2 MB of an answer are kept.
- Redirects are shown and not followed, so a key in a header never goes to another address.
- Plain `http` works only for this phone (`localhost` and `127.0.0.1`); every other address needs `https`.
- Variables work for files stored on this phone, not for files on a server.
