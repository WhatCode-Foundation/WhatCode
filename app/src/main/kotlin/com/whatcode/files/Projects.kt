package com.whatcode.files

import java.io.File

/** Making a new project: a folder with a README in the folder that holds the projects. No Android here (unit tested). */
object Projects {

    /** The name of the folder on the phone's storage that new projects go in. */
    const val HOME = "WhatCodeProjects"

    fun create(home: File, name: String): File {
        if (!home.isDirectory && !home.mkdirs()) throw FileOpException("Couldn't create ${home.name}")
        val project = FileOps.createFolder(home, name.trim())
        FileOps.createFile(project, "README.md").writeText("# ${project.name}\n")
        return project
    }
}
