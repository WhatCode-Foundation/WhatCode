package com.whatcode.actions

import com.whatcode.lsp.Json
import java.io.File
import java.security.MessageDigest

/**
 * The person's actions, one file each in [dir], with their approvals and the latest runs. An approval is kept apart
 * from the action, so a file that is changed or brought in from elsewhere does not run until it is approved again.
 */
class ActionStore(private val dir: File) {

    class Past(val time: Long, val action: String, val ok: Boolean, val log: List<String>)

    private val actions get() = File(dir, "actions")
    private val approvals get() = File(dir, "approved.json")
    private val history get() = File(dir, "runs.jsonl")

    fun all(): List<Action> = actions.listFiles().orEmpty().filter { it.name.endsWith(".json") }
        .mapNotNull { runCatching { ActionFormat.parse(it.readText()) }.getOrNull() }
        .sortedBy { it.name.lowercase() }

    fun get(name: String): Action? = all().firstOrNull { it.name.equals(name, ignoreCase = true) }

    /** Saves [action]; one of the same name is replaced. [approve] is true only when the person saw it and agreed. */
    fun save(action: Action, approve: Boolean) {
        actions.mkdirs()
        fileFor(action.name).writeText(ActionFormat.write(action))
        setApproval(action.name, if (approve) ActionFormat.fingerprint(action) else null)
    }

    fun delete(name: String) {
        fileFor(name).delete()
        setApproval(name, null)
    }

    fun approved(name: String): Action? = get(name)?.takeIf { approvalMap()[key(it.name)] == ActionFormat.fingerprint(it) }

    @Synchronized
    fun record(time: Long, action: String, result: RunResult) {
        dir.mkdirs()
        val line = Json.write(mapOf("time" to time.toString(), "action" to action, "ok" to result.ok, "log" to result.log.takeLast(MAX_LINES)))
        val kept = (if (history.isFile) history.readLines() else emptyList()) + line
        history.writeText(kept.takeLast(MAX_RUNS).joinToString("\n", postfix = "\n"))
    }

    /** The latest runs, newest first. */
    fun runs(): List<Past> = (if (history.isFile) history.readLines() else emptyList()).mapNotNull { line ->
        val map = runCatching { Json.parse(line) }.getOrNull() as? Map<*, *> ?: return@mapNotNull null
        Past(
            (map["time"] as? String)?.toLongOrNull() ?: return@mapNotNull null,
            map["action"] as? String ?: return@mapNotNull null,
            map["ok"] == true,
            (map["log"] as? List<*>).orEmpty().map { it.toString() },
        )
    }.reversed()

    private fun key(name: String) = name.lowercase()

    /** A file name made from a hash of the name, so that no name can point outside the folder or be too long. */
    private fun fileFor(name: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key(name).toByteArray(Charsets.UTF_8))
        return File(actions, hash.joinToString("") { "%02x".format(it) } + ".json")
    }

    private fun approvalMap(): Map<*, *> =
        runCatching { Json.parse(approvals.readText()) as? Map<*, *> }.getOrNull() ?: emptyMap<String, String>()

    @Synchronized
    private fun setApproval(name: String, fingerprint: String?) {
        dir.mkdirs()
        val map = LinkedHashMap<String, String>()
        for ((k, v) in approvalMap()) map[k.toString()] = v.toString()
        if (fingerprint == null) map.remove(key(name)) else map[key(name)] = fingerprint
        approvals.writeText(Json.write(map))
    }

    private companion object {
        const val MAX_RUNS = 100
        const val MAX_LINES = 60
    }
}
