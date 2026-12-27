package com.whatcode.files

import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProjectsTest {

    @Test fun makesAFolderWithAReadmeAndRefusesATakenName() {
        val temp = Files.createTempDirectory("projects").toFile()
        try {
            val home = temp.resolve("home")
            val project = Projects.create(home, " demo ")
            assertEquals("# demo\n", project.resolve("README.md").readText())
            assertThrows(FileOpException::class.java) { Projects.create(home, "demo") }
            assertThrows(FileOpException::class.java) { Projects.create(home, "../out") }
        } finally {
            temp.deleteRecursively()
        }
    }
}
