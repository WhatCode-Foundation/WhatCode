package com.whatcode.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri

/** The tools of the Assistant section. Only the bubble has them; the agent does not. */
object PersonalTools {

    val NAMES = setOf(
        "todo_add", "todo_list", "todo_done", "todo_delete", "note_add", "note_list", "note_delete",
        "site_add", "open_named", "routine_add", "routine_list", "daily_summary", "remember_fact", "fact_delete",
    )

    fun prompt(context: Context): String {
        val facts = PersonalStore.of(context).list(PersonalStore.Kind.FACTS).joinToString("\n") { it.value }
        return "\nTools for the person's own lists. It is now ${Personal.format(System.currentTimeMillis())}.\n" +
            "todo_add {text, at, repeat}: at is optional, \"yyyy-MM-dd HH:mm\", and sets a reminder; repeat is daily or weekly, with at\n" +
            "todo_list {}\ntodo_done {id}\ntodo_delete {id}\n" +
            "note_add {text}\nnote_list {}\nnote_delete {id}\n" +
            "site_add {name, url}\nopen_named {name}: open an installed app, else a saved website\n" +
            "routine_add {name, steps}: steps are plain requests, one per line\nroutine_list {}\ndaily_summary {}\n" +
            "remember_fact {fact}: when the person shares a lasting fact about themselves that would help later, offer to " +
            "save it; they are always asked first. Never save passwords, keys or card or ID numbers\nfact_delete {id}\n" +
            if (facts.isEmpty()) "" else "\n" + Protocol.data("Facts the person saved about themselves", facts) + "\n"
    }

    fun summary(context: Context): String {
        val open = PersonalStore.of(context).todos().filter { !it.done }
        if (open.isEmpty()) return context.getString(com.whatcode.R.string.personal_no_todos)
        val today = Personal.format(System.currentTimeMillis()).take(10)
        val now = open.filter { it.due != null && Personal.format(it.due).take(10) <= today }
        val lines = (now.ifEmpty { open }).take(10).joinToString("\n") { "• " + it.text + (it.due?.let { d -> "  (${Personal.format(d)})" } ?: "") }
        return context.getString(com.whatcode.R.string.personal_summary, now.size, open.size) + "\n" + lines
    }

    fun browse(context: Context, url: String): Boolean =
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

    /** The saved websites that [name] may mean. */
    fun sites(context: Context, name: String): List<PersonalStore.Entry> {
        val all = PersonalStore.of(context).list(PersonalStore.Kind.SITES)
        return PhoneActions.matchApps(name, all.map { it.name }).map { all[it] }
    }

    fun routine(context: Context, request: String): PersonalStore.Entry? {
        val words = request.trim().trimEnd('.', '!').removePrefix("run ").removePrefix("Run ")
        return PersonalStore.of(context).list(PersonalStore.Kind.ROUTINES).firstOrNull { it.name.equals(words, ignoreCase = true) }
    }

    fun routineRequest(routine: PersonalStore.Entry): String = "Do these steps, which I saved as \"${routine.name}\":\n${routine.value}"

    fun openNamed(context: Context, name: String): String {
        val launchers = context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .distinctBy { it.activityInfo.packageName }
        val labels = launchers.map { it.loadLabel(context.packageManager).toString() }
        val apps = PhoneActions.matchApps(name, labels)
        if (apps.size > 1) return "Several apps match: " + apps.joinToString { labels[it] } + ". Ask which one."
        if (apps.size == 1) {
            val start = context.packageManager.getLaunchIntentForPackage(launchers[apps[0]].activityInfo.packageName)
                ?: throw ToolError("That app cannot be opened.")
            context.startActivity(start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Opened ${labels[apps[0]]}."
        }
        val found = sites(context, name)
        if (found.size != 1) throw ToolError(if (found.isEmpty()) "No app or saved website has that name." else "Several websites match: " + found.joinToString { it.name })
        if (!browse(context, found[0].value)) throw ToolError("No browser could open it.")
        return "Opened ${found[0].name}."
    }

    fun step(context: Context, call: ToolCall): Step {
        val store = PersonalStore.of(context)
        fun arg(name: String) = call.arg(name).trim().ifEmpty { throw ToolError("${call.tool} needs \"$name\".") }
        fun id() = arg("id").toLongOrNull() ?: throw ToolError("id is a number from the list.")
        fun free(title: String, detail: String, run: () -> String) = Step(ActionKind.PERSONAL, title, detail, run = run).apply { free = true }
        fun asked(title: String, detail: String, run: () -> String) = Step(ActionKind.PERSONAL, title, detail, run = run)
        fun entries(kind: PersonalStore.Kind) = store.list(kind).joinToString("\n") { "${it.id}. ${it.name}: ${it.value}" }.ifEmpty { "Nothing saved." }
        return when (call.tool) {
            "todo_add" -> {
                val text = arg("text")
                val at = call.arg("at").trim()
                val due = if (at.isEmpty()) null else Personal.due(at, System.currentTimeMillis()) ?: throw ToolError("at must be yyyy-MM-dd HH:mm.")
                val repeat = Personal.repeat(call.arg("repeat"))
                free("Add a to-do", text) {
                    store.addTodo(text, due, repeat)
                    Reminders.sync(context)
                    if (due != null && !Reminders.allowed(context)) {
                        "Added, but notifications are off: the person must allow them in the Assistant section."
                    } else {
                        "Added."
                    }
                }
            }
            "todo_list" -> free("Read your to-dos", "") {
                store.todos().joinToString("\n") { "${it.id}. [${if (it.done) "x" else " "}] ${it.text}" + (it.due?.let { d -> " at ${Personal.format(d)}" } ?: "") }
                    .ifEmpty { "Nothing saved." }
            }
            "todo_done" -> id().let { n -> free("Tick off a to-do", store.todo(n)?.text.orEmpty()) { store.setDone(n, true); Reminders.sync(context); "Done." } }
            "todo_delete" -> id().let { n -> asked("Delete a to-do", store.todo(n)?.text.orEmpty()) { Reminders.cancel(context, n); store.deleteTodo(n); "Deleted." } }
            "note_add" -> arg("text").let { t -> free("Save a note", t) { store.add(PersonalStore.Kind.NOTES, t.lineSequence().first().take(60), t); "Saved." } }
            "note_list" -> free("Read your notes", "") { entries(PersonalStore.Kind.NOTES) }
            "note_delete" -> id().let { n -> asked("Delete a note", "Note $n") { store.delete(PersonalStore.Kind.NOTES, n); "Deleted." } }
            "site_add" -> {
                val name = arg("name")
                val url = Personal.site(arg("url")) ?: throw ToolError("That is not a web address.")
                asked("Save a website", "$name\n$url") { store.add(PersonalStore.Kind.SITES, name, url); "Saved." }
            }
            "open_named" -> arg("name").let { n -> Step(ActionKind.NAVIGATE, "Open $n", n) { openNamed(context, n) } }
            "routine_add" -> {
                val name = arg("name")
                val steps = arg("steps")
                asked("Save a routine", "$name\n$steps") { store.add(PersonalStore.Kind.ROUTINES, name, steps); "Saved." }
            }
            "routine_list" -> free("Read your routines", "") { entries(PersonalStore.Kind.ROUTINES) }
            "daily_summary" -> free("Read today's to-dos", "") { summary(context) }
            "remember_fact" -> arg("fact").let { f -> asked("Save this about you?", f) { store.add(PersonalStore.Kind.FACTS, f.take(60), f); "Saved." } }
            "fact_delete" -> id().let { n -> asked("Forget a fact about you", "Fact $n") { store.delete(PersonalStore.Kind.FACTS, n); "Deleted." } }
            else -> throw ToolError("There is no tool called ${call.tool}.")
        }
    }
}
