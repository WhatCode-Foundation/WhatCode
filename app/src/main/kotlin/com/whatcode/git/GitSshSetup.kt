package com.whatcode.git

import android.content.Context
import com.whatcode.remote.Credentials
import com.whatcode.remote.remoteStore
import org.eclipse.jgit.transport.SshSessionFactory

/**
 * Connects [GitSsh] to the app's saved keys. The picked key and the trusted servers have a file of their own, which
 * is not part of a settings backup: the private keys are not either.
 */
object GitSshSetup {

    private const val FILE = "git_ssh"
    private const val KEY = "key"
    private const val HOST = "host."

    private fun prefs(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun install(context: Context) {
        val app = context.applicationContext
        SshSessionFactory.setInstance(
            GitSsh(
                key = { credentials(app) },
                trusted = { prefs(app).getString(HOST + it, null) },
                trust = { host, print -> prefs(app).edit().putString(HOST + host, print).apply() },
            ),
        )
    }

    private fun credentials(context: Context): Credentials? =
        selected(context)?.let { runCatching { remoteStore(context).keyCredentials(it) }.getOrNull() }

    fun selected(context: Context): String? = prefs(context).getString(KEY, null)

    fun select(context: Context, id: String?) {
        prefs(context).edit().putString(KEY, id).apply()
    }

    fun forgetServers(context: Context) {
        val edit = prefs(context).edit()
        prefs(context).all.keys.filter { it.startsWith(HOST) }.forEach { edit.remove(it) }
        edit.apply()
    }
}
