package com.whatcode.explorer

import com.whatcode.ui.ui
import android.app.Activity
import android.graphics.Typeface
import android.os.Environment
import android.widget.Toast
import com.whatcode.R
import com.whatcode.files.FolderSource
import com.whatcode.files.Projects
import com.whatcode.files.StorageAccess
import com.whatcode.files.Workspace
import java.io.File

/** The folder new projects are made in. */
internal fun projectsHome(): File = File(Environment.getExternalStorageDirectory(), Projects.HOME)

/** Asks for a name, makes the project and opens it in the editor. */
internal fun newProject(activity: Activity, workspace: Workspace) {
    fun toast(message: String) = Toast.makeText(activity, activity.ui(message), Toast.LENGTH_LONG).show()
    if (!StorageAccess.granted(activity)) {
        toast(activity.getString(R.string.projects_access_new_project))
        StorageAccess.openSettings(activity)
        return
    }
    askName(activity, Typeface.DEFAULT, activity.getString(R.string.projects_new_dialog_title), "", activity.getString(R.string.common_create)) { name ->
        try {
            val created = Projects.create(projectsHome(), name)
            workspace.openSource(FolderSource.Phone(created.absolutePath))
            toast(activity.getString(R.string.projects_created_in, Projects.HOME, created.name))
        } catch (e: Exception) {
            toast(e.message ?: activity.getString(R.string.projects_create_failed))
        }
    }
}
