package com.whatcode.assistant

import com.whatcode.lsp.Json

/** A command run after the agent writes a file whose path fits [files]. */
class EditHook(val files: String, val command: String)

/** A kind of helper the person described. */
class HelperType(val name: String, val instructions: String, val tools: Set<String>)

/** An MCP server: reached at [url] with [headers], or started with [command] in the built-in Linux. */
class McpServer(val name: String, val url: String, val headers: Map<String, String>, val command: String)

/**
 * The person's hooks, helper types and MCP servers for a project, written as JSON. It is kept in the app's private
 * storage and never read from the project, so a cloned repository cannot make anything run. No Android here
 * (unit tested).
 */
class AgentConfig(
    val afterEdit: List<EditHook> = emptyList(),
    val beforeCommit: List<String> = emptyList(),
    val helpers: Map<String, HelperType> = emptyMap(),
    val servers: List<McpServer> = emptyList(),
) {

    companion object {
        private val NAME = Regex("[a-z0-9_-]{1,30}")
        private val COMMIT = Regex("\\bgit\\b[^;&|\\n]*\\bcommit\\b")

        /** Whether [command] makes a commit, so that the hooks before one run. */
        fun commits(command: String) = COMMIT.containsMatchIn(command)

        const val EXAMPLE = """{
  "hooks": {
    "after_edit": [{"files": "**/*.js", "command": "npx eslint \"${'$'}FILE\""}],
    "before_commit": ["npm test"]
  },
  "helpers": {
    "reviewer": {"instructions": "Look for bugs and report them.", "tools": ["read_file", "search", "glob"]}
  },
  "mcp": {
    "docs": {"url": "https://example.com/mcp", "headers": {"Authorization": "Bearer ..."}},
    "files": {"command": "npx -y some-mcp-server"}
  }
}"""

        /** [text] as settings; an empty text is no settings. Throws [ToolError] with what is wrong. */
        fun parse(text: String): AgentConfig {
            if (text.isBlank()) return AgentConfig()
            val root = runCatching { Json.parse(text) }.getOrNull() as? Map<*, *> ?: throw ToolError("This is not a JSON object.")
            val hooks = obj(root, "hooks")
            val after = list(hooks, "after_edit").map {
                val hook = it as? Map<*, *> ?: throw ToolError("An after_edit hook is {\"files\": ..., \"command\": ...}.")
                EditHook(word(hook, "files").ifEmpty { "**" }, word(hook, "command").ifEmpty { throw ToolError("A hook needs a command.") })
            }
            val before = list(hooks, "before_commit").map { it as? String ?: throw ToolError("before_commit is a list of commands.") }
            val helpers = obj(root, "helpers").entries.associate { (key, value) ->
                val name = name(key)
                if (SubAgent.Kind.values().any { it.key == name }) throw ToolError("The helper name $name is taken.")
                val map = value as? Map<*, *> ?: throw ToolError("Helper $name is {\"instructions\": ..., \"tools\": [...]}.")
                val tools = list(map, "tools").map { it.toString() }.toSet().ifEmpty { SubAgent.Kind.EXPLORE.tools }
                val unknown = tools - SubAgent.CUSTOM_TOOLS
                if (unknown.isNotEmpty()) throw ToolError("Helper $name cannot have: ${unknown.joinToString()}.")
                name to HelperType(name, word(map, "instructions").take(4_000), tools)
            }
            val servers = obj(root, "mcp").entries.map { (key, value) ->
                val name = name(key)
                val map = value as? Map<*, *> ?: throw ToolError("Server $name needs a url or a command.")
                val url = word(map, "url")
                val command = word(map, "command")
                if (url.isEmpty() == command.isEmpty()) throw ToolError("Server $name needs a url or a command, not both.")
                if (url.isNotEmpty() && !url.startsWith("https://") && !url.startsWith("http://127.0.0.1") && !url.startsWith("http://localhost")) {
                    throw ToolError("Server $name: the url is https, or a server on this phone.")
                }
                val headers = obj(map, "headers").entries.associate { it.key.toString() to it.value.toString() }
                McpServer(name, url, headers, command)
            }
            return AgentConfig(after, before, helpers, servers)
        }

        private fun name(key: Any?): String = key.toString().takeIf { NAME.matches(it) }
            ?: throw ToolError("Names are up to 30 small letters, digits, - and _: $key")

        private fun obj(map: Map<*, *>, key: String): Map<*, *> =
            map[key]?.let { it as? Map<*, *> ?: throw ToolError("$key is an object.") } ?: emptyMap<Any, Any>()

        private fun list(map: Map<*, *>, key: String): List<Any?> =
            map[key]?.let { it as? List<*> ?: throw ToolError("$key is a list.") } ?: emptyList()

        private fun word(map: Map<*, *>, key: String): String = (map[key] as? String).orEmpty().trim()
    }
}
