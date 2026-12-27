# The API tester

Send REST and GraphQL requests from the app and read the answers.

Open the side menu, show the screen options with **<** if needed, and tap the **API** icon on the side rail. Type an address, choose the method, add headers and a body, then tap **Send**. Addresses need `https`; plain `http` works only for this phone (`localhost` and `127.0.0.1`).

## GraphQL

Tap **REST** to switch to **GraphQL**. Type a query and its variables. **Explore the schema** lists the server's types, and tapping a query or mutation writes it for you.

## Collections, history and environments

The **⋮** menu keeps saved collections and the last 50 requests sent. An environment holds `NAME=value` lines; write `{{NAME}}` in a request to use one. These are left out of settings backups; see [Permissions and privacy](../07-reference/02-permissions-and-privacy.md) for where they are kept.

## Import and `.http` files

The same menu imports a cURL command or a Postman collection, opens a `.http` file, and adds the current request to a `.http` file in your project.
