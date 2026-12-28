package com.whatcode.assistant

import com.whatcode.ui.ui
import android.app.Activity
import android.app.AlertDialog
import android.text.Editable
import android.text.TextWatcher
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.whatcode.R
import com.whatcode.git.GitUi
import com.whatcode.hosting.HttpsHostHttp
import com.whatcode.ui.AppTheme

/** Lets the person pick a model from the ones the service offers, or type a name when it offers no list. */
object ModelPicker {

    /** [small] picks the model for quick jobs, for which an empty name means the main one. [done] runs after a change. */
    fun show(activity: Activity, small: Boolean = false, agent: Boolean = true, done: () -> Unit) {
        val settings = settingsFor(activity, agent)
        val endpoint = if (small) settings.smallEndpoint else settings.endpoint
        if (endpoint == null) return toast(activity, activity.getString(R.string.model_pick_no_address))
        val key = if (endpoint.local) null else settings.key()
        if (!endpoint.local && key == null) return toast(activity, activity.getString(R.string.model_pick_no_key))
        toast(activity, activity.getString(R.string.model_pick_loading))
        Thread {
            val result = runCatching { ModelList.fetch(HttpsHostHttp(loopbackHttp = true), endpoint, key) }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.exceptionOrNull()?.let { toast(activity, it.message ?: it.javaClass.simpleName) }
                list(activity, small, agent, result.getOrDefault(emptyList()), done)
            }
        }.start()
    }

    private fun list(activity: Activity, small: Boolean, agent: Boolean, models: List<String>, done: () -> Unit) {
        val settings = settingsFor(activity, agent)
        fun save(name: String) {
            if (small) settings.smallModel = name else settings.model = name
            done()
        }
        if (models.isEmpty()) return type(activity, small, agent, ::save)

        val builder = AppTheme.dialogBuilder(activity)
        val context = builder.context
        val none = if (small) activity.getString(R.string.model_pick_same) else null
        // The Assistant is shown which names suit it; the Agent gets the plain list.
        val names = if (agent) models else ModelAdvice.sorted(models)
        fun label(name: String) = when (if (agent) null else ModelAdvice.fit(name)) {
            ModelAdvice.Fit.RECOMMENDED -> activity.getString(R.string.model_pick_recommended, name)
            ModelAdvice.Fit.THINKING -> activity.getString(R.string.model_pick_thinks, name)
            ModelAdvice.Fit.NOT_CHAT -> activity.getString(R.string.model_pick_not_chat, name)
            ModelAdvice.Fit.OTHER, null -> name
        }
        val shown = ArrayList<String>()
        val adapter = ArrayAdapter(context, android.R.layout.simple_list_item_1, ArrayList<String>())
        fun filter(text: String) {
            adapter.clear()
            shown.clear()
            if (none != null && text.isEmpty()) shown.add("")
            shown.addAll(names.filter { it.contains(text, ignoreCase = true) })
            adapter.addAll(shown.map { if (it.isEmpty()) none.orEmpty() else label(it) })
        }
        filter("")
        val search = EditText(context).apply {
            hint = activity.getString(R.string.model_pick_search)
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) = filter(s?.toString().orEmpty().trim())
            })
        }
        val view = ListView(context).apply { this.adapter = adapter }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            if (!agent) addView(TextView(context).apply {
                text = activity.getString(R.string.model_pick_advice)
                val pad = GitUi.dp(activity, 20)
                setPadding(pad, pad / 2, pad, pad / 2)
            })
            addView(search)
            addView(view, LinearLayout.LayoutParams(-1, -2, 1f))
        }
        val dialog: AlertDialog = builder
            .setTitle(activity.getString(if (small) R.string.model_pick_small_title else R.string.model_pick_title))
            .setView(box)
            .setNeutralButton(R.string.model_pick_type) { _, _ -> type(activity, small, agent, ::save) }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
        view.setOnItemClickListener { _, _, i, _ ->
            val name = shown.getOrNull(i) ?: return@setOnItemClickListener
            dialog.dismiss()
            save(name)
        }
        AppTheme.styleDialog(dialog, activity)
    }

    private fun type(activity: Activity, small: Boolean, agent: Boolean, save: (String) -> Unit) {
        val settings = settingsFor(activity, agent)
        val current = if (small) settings.smallModel else settings.model
        val title = activity.getString(if (small) R.string.model_pick_small_title else R.string.model_pick_title)
        GitUi.ask(activity, title, listOf(Triple(title, current, false)), activity.getString(R.string.common_save)) { v ->
            val name = v[0].trim()
            if (name.isEmpty() || AssistantSettings.isModel(name)) save(name)
            else toast(activity, activity.getString(R.string.set_a_asst_model_invalid, AssistantSettings.MAX_MODEL))
        }
    }

    private fun settingsFor(activity: Activity, agent: Boolean) =
        if (agent) agentSettings(activity.applicationContext) else assistantSettings(activity.applicationContext)

    private fun toast(activity: Activity, text: String) = Toast.makeText(activity, activity.ui(text), Toast.LENGTH_SHORT).show()
}
