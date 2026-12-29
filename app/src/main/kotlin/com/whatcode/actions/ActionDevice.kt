package com.whatcode.actions

import android.Manifest
import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** The steps that change a setting of the phone, work with files or send a request. */
object ActionDevice {

    private const val MAX_BYTES = 1_048_576
    private var torch = false

    fun volume(context: Context, level: String, stream: String) {
        val audio = context.getSystemService(AudioManager::class.java)
        val kind = when (stream.lowercase()) {
            "ring" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "notification" -> AudioManager.STREAM_NOTIFICATION
            else -> AudioManager.STREAM_MUSIC
        }
        audio.setStreamVolume(kind, percent(level) * audio.getStreamMaxVolume(kind) / 100, 0)
    }

    fun flashlight(context: Context, state: String) {
        val cameras = context.getSystemService(CameraManager::class.java)
        val id = cameras.cameraIdList.firstOrNull {
            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: error("This phone has no flashlight.")
        val on = when (state.lowercase()) {
            "on" -> true
            "off" -> false
            else -> !torch
        }
        cameras.setTorchMode(id, on)
        torch = on
    }

    fun brightness(context: Context, level: String) {
        check(Settings.System.canWrite(context)) { "Allow WhatCode to change system settings first." }
        val resolver = context.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, percent(level) * 255 / 100)
    }

    private fun percent(level: String) = (level.toDoubleOrNull() ?: error("\"$level\" is not a number.")).toInt().coerceIn(0, 100)

    fun filesAllowed(context: Context): Boolean = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Only shared storage: the private files of the app hold the approvals, which no action may write. */
    private fun file(context: Context, path: String): File {
        check(filesAllowed(context)) { "Allow WhatCode to access all files first." }
        @Suppress("DEPRECATION")
        val root = Environment.getExternalStorageDirectory()
        val file = (if (path.startsWith("/")) File(path) else File(root, path)).canonicalFile
        require(file.path.startsWith("/storage/") || file.path.startsWith(root.canonicalPath + "/")) {
            "Actions work with files in shared storage only."
        }
        return file
    }

    fun read(context: Context, path: String): String {
        val file = file(context, path)
        require(file.isFile) { "There is no file at $path." }
        require(file.length() <= MAX_BYTES) { "The file is larger than 1 MB." }
        return file.readText()
    }

    fun write(context: Context, path: String, text: String, append: Boolean) {
        val file = file(context, path)
        file.parentFile?.mkdirs()
        if (append) file.appendText(text) else file.writeText(text)
    }

    /** One file or one empty folder. */
    fun delete(context: Context, path: String) {
        if (!file(context, path).delete()) error("$path could not be deleted.")
    }

    fun list(context: Context, path: String): String {
        val names = file(context, path).list() ?: error("$path is not a folder.")
        return names.sorted().joinToString("\n")
    }

    fun http(url: String, method: String, body: String, type: String): String {
        require(url.startsWith("http://") || url.startsWith("https://")) { "Only web addresses are requested." }
        val verb = method.ifBlank { "POST" }.uppercase()
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = verb
            connection.connectTimeout = 30_000
            connection.readTimeout = 60_000
            if (body.isNotEmpty() && verb != "GET") {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", type.ifBlank { "application/json" })
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            val stream: InputStream? = if (code < 400) connection.inputStream else connection.errorStream
            val answer = stream?.use { input ->
                val buffer = ByteArray(MAX_BYTES)
                var size = 0
                while (size < buffer.size) {
                    val read = input.read(buffer, size, buffer.size - size)
                    if (read < 0) break
                    size += read
                }
                String(buffer, 0, size)
            }.orEmpty()
            check(code < 400) { "The server answered $code. ${answer.take(200)}" }
            return answer
        } finally {
            connection.disconnect()
        }
    }

    /** Android lets only the app in front read the clipboard, so an unseen screen is opened for a moment. */
    fun clipboard(context: Context, halted: () -> Boolean): String = ActionPrompt.fetch(halted) { id ->
        context.startActivity(
            Intent(context, ActionClipActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .setData(Uri.fromParts("clip", "$id", null)),
        )
    } ?: error("The clipboard could not be read. Allow WhatCode to show over other apps.")
}

class ActionClipActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val id = intent.data?.schemeSpecificPart?.toIntOrNull() ?: return finish()
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        ActionPrompt.reply(id, clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty())
        finish()
    }
}
