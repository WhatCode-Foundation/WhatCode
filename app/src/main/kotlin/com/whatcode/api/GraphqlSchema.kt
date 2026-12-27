package com.whatcode.api

import com.whatcode.lsp.Json

/** The schema a GraphQL server tells about itself, and queries built from it. No Android here (unit tested). */
class GraphqlSchema(val types: Map<String, Type>, val roots: List<Pair<String, String>>) {

    /** A reference to a type, written the way GraphQL writes it, such as `[User!]!`. [named] is the type inside. */
    class Ref(val written: String, val named: String) {
        val required: Boolean get() = written.endsWith("!")
    }

    class Field(val name: String, val type: Ref, val args: List<Pair<String, Ref>>)

    class Type(val name: String, val kind: String, val fields: List<Field>, val values: List<String>)

    /**
     * An operation that asks for [field] of the root [operation] (`query`, `mutation` or `subscription`), with its
     * required arguments as variables and every plain field of the answer. Returns the query and the variables.
     */
    fun operation(operation: String, field: Field): Pair<String, String> {
        val required = field.args.filter { it.second.required }
        val declared = if (required.isEmpty()) "" else required.joinToString(", ", "(", ")") { "\$${it.first}: ${it.second.written}" }
        val passed = if (required.isEmpty()) "" else required.joinToString(", ", "(", ")") { "${it.first}: \$${it.first}" }
        val answer = types[field.type.named]
        val wanted = if (answer == null || answer.fields.isEmpty()) "" else {
            val plain = answer.fields.filter { f -> f.args.none { it.second.required } && types[f.type.named]?.fields.orEmpty().isEmpty() && types[f.type.named]?.kind != "UNION" }
            val lines = plain.map { it.name }.ifEmpty { listOf("__typename") }
            lines.joinToString("\n", " {\n", "\n  }") { "    $it" }
        }
        val query = "$operation ${field.name.replaceFirstChar { it.uppercase() }}$declared {\n  ${field.name}$passed$wanted\n}"
        val variables = if (required.isEmpty()) "" else Json.write(required.associate { it.first to null })
        return query to variables
    }

    companion object {
        private const val TYPE_REF = "kind name ofType { kind name ofType { kind name ofType { kind name ofType { kind name } } } }"

        val INTROSPECTION = """
            query Introspection {
              __schema {
                queryType { name }
                mutationType { name }
                subscriptionType { name }
                types {
                  kind
                  name
                  fields(includeDeprecated: true) { name args { name type { $TYPE_REF } } type { $TYPE_REF } }
                  inputFields { name type { $TYPE_REF } }
                  enumValues(includeDeprecated: true) { name }
                }
              }
            }
        """.trimIndent()

        private fun ref(value: Any?): Ref? {
            val m = value as? Map<*, *> ?: return null
            return when (m["kind"]) {
                "NON_NULL" -> ref(m["ofType"])?.let { Ref(it.written + "!", it.named) }
                "LIST" -> ref(m["ofType"])?.let { Ref("[" + it.written + "]", it.named) }
                else -> (m["name"] as? String)?.let { Ref(it, it) }
            }
        }

        private fun maps(value: Any?): List<Map<*, *>> = (value as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()

        /** The schema in the answer to [INTROSPECTION], or null when there is none in it. */
        fun parse(answer: String): GraphqlSchema? {
            val root = runCatching { Json.parse(answer) }.getOrNull() as? Map<*, *>
            val schema = (root?.get("data") as? Map<*, *>)?.get("__schema") as? Map<*, *> ?: return null
            fun field(m: Map<*, *>): Field? {
                val name = m["name"] as? String ?: return null
                val args = maps(m["args"]).mapNotNull { a -> ref(a["type"])?.let { (a["name"] as? String ?: return@mapNotNull null) to it } }
                return Field(name, ref(m["type"]) ?: return null, args)
            }
            val types = LinkedHashMap<String, Type>()
            for (t in maps(schema["types"])) {
                val name = t["name"] as? String ?: continue
                if (name.startsWith("__")) continue
                val fields = (maps(t["fields"]) + maps(t["inputFields"])).mapNotNull { field(it) }
                types[name] = Type(name, t["kind"] as? String ?: "", fields, maps(t["enumValues"]).mapNotNull { it["name"] as? String })
            }
            val roots = listOf("query" to "queryType", "mutation" to "mutationType", "subscription" to "subscriptionType")
                .mapNotNull { (word, key) -> ((schema[key] as? Map<*, *>)?.get("name") as? String)?.let { word to it } }
            return GraphqlSchema(types, roots)
        }
    }
}
