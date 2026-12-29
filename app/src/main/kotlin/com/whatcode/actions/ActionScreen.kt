package com.whatcode.actions

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper

/** Reads and controls what is on screen, with [ActionShell]. Called on a run's thread. */
class ActionScreen(private val context: Context) {

    private fun sh(vararg command: String) = ActionShell.run(context, *command)

    private fun nodes(): List<ActionShellText.Node> {
        sh("uiautomator", "dump", DUMP)
        val xml = sh("cat", DUMP)
        sh("rm", "-f", DUMP)
        return ActionShellText.nodes(xml)
    }

    private fun find(words: String): ActionShellText.Node {
        val nodes = nodes()
        return nodes.firstOrNull { it.words.equals(words, ignoreCase = true) }
            ?: nodes.firstOrNull { it.words.contains(words, ignoreCase = true) }
            ?: error("Nothing on screen says \"$words\".")
    }

    private fun touch(x: Int, y: Int) {
        sh("input", "tap", "$x", "$y")
    }

    fun tap(words: String) = find(words).let { touch(it.x, it.y) }

    fun longPress(words: String) {
        val node = find(words)
        sh("input", "swipe", "${node.x}", "${node.y}", "${node.x}", "${node.y}", "700")
    }

    /** Puts [words] into the focused text field, or the first one. Password fields are left alone. */
    fun type(words: String) {
        val nodes = nodes()
        val field = nodes.firstOrNull { it.editable && it.focused }
            ?: nodes.firstOrNull { it.editable && !it.password } ?: error("There is no text field on screen.")
        if (field.password) error("Passwords are never typed.")
        if (!field.focused) touch(field.x, field.y)
        // What the field holds is replaced: to its end, then deleted.
        if (field.words.isNotEmpty()) {
            val deletes = Array(minOf(field.words.length, MAX_DELETE)) { "67" }
            sh("input", "keyevent", "123", *deletes)
        }
        if (words.all { it in ' '..'~' } && "%s" !in words) {
            sh("input", "text", words.replace(" ", "%s"))
        } else {
            // "input text" cannot write other letters, so they are pasted.
            Handler(Looper.getMainLooper()).post {
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("WhatCode", words))
            }
            Thread.sleep(300)
            sh("input", "keyevent", "279")
        }
    }

    /** The words on screen, one thing a line. Passwords are left out. */
    fun read(): String {
        val lines = StringBuilder()
        for (node in nodes()) {
            val words = if (node.password) "(hidden)" else node.words
            if (words.isEmpty() && !node.editable) continue
            val kind = if (node.editable) "field" else if (node.clickable) "button" else "text"
            if (lines.length < 6_000) lines.append(kind).append(": ").append(words.replace('\n', ' ').take(120)).append('\n')
        }
        return lines.toString().ifEmpty { "Nothing readable is on screen." }
    }

    /** Moves a finger across the middle of the screen. */
    fun swipe(direction: String) {
        val (dx, dy) = when (direction.trim().lowercase()) {
            "up" -> 0f to -1f
            "down" -> 0f to 1f
            "left" -> -1f to 0f
            "right" -> 1f to 0f
            else -> error("The direction is up, down, left or right.")
        }
        val screen = context.resources.displayMetrics
        val x = screen.widthPixels / 2f
        val y = screen.heightPixels / 2f
        val reachX = screen.widthPixels * 0.35f
        val reachY = screen.heightPixels * 0.25f
        sh(
            "input", "swipe", "${(x - dx * reachX).toInt()}", "${(y - dy * reachY).toInt()}",
            "${(x + dx * reachX).toInt()}", "${(y + dy * reachY).toInt()}", "300",
        )
    }

    /** "down" shows what is further down, so the finger goes up. */
    fun scroll(direction: String) = swipe(if (direction.trim().lowercase() == "up") "down" else "up")

    fun press(button: String) {
        val key = when (button.trim().lowercase()) {
            "back" -> "4"
            "home" -> "3"
            "recents" -> "187"
            else -> error("The button is back, home or recents.")
        }
        sh("input", "keyevent", key)
    }

    private companion object {
        const val DUMP = "/data/local/tmp/whatcode-screen.xml"
        const val MAX_DELETE = 400
    }
}
