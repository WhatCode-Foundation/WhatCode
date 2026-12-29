package com.whatcode.actions

import android.content.Context
import com.whatcode.assistant.PersonalStore
import java.io.File

/** Where the app keeps its actions, and the move of saved routines into them. */
object Actions {

    private var instance: ActionStore? = null

    /**
     * The store, in the folder that is left out of backups. Routines found in the personal list become actions: the
     * ones that were already there the first time stay approved, and ones that arrive later (an import of an older
     * file) wait for approval.
     */
    @Synchronized
    fun of(context: Context): ActionStore {
        val app = context.applicationContext
        val store = instance ?: ActionStore(File(app.noBackupFilesDir, "assistant_actions")).also { instance = it }
        val personal = PersonalStore.of(app)
        val prefs = app.getSharedPreferences("actions", Context.MODE_PRIVATE)
        val first = !prefs.getBoolean("routines_moved", false)
        for (routine in personal.list(PersonalStore.Kind.ROUTINES)) {
            val action = ActionBlocks.fromRoutine(routine.name, routine.value)
            if (action != null && store.get(action.name)?.steps != action.steps) {
                val name = ActionBlocks.freeName(action.name) { store.get(it) != null }
                store.save(action.copy(name = name, triggers = listOf(Trigger("phrase", mapOf("say" to name)))), approve = first)
            }
            personal.delete(PersonalStore.Kind.ROUTINES, routine.id)
        }
        if (first) prefs.edit().putBoolean("routines_moved", true).apply()
        return store
    }
}
