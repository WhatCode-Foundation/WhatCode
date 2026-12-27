package com.whatcode.files

import java.nio.file.Files
import java.util.zip.ZipFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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

    @Test fun listsProjectsAndExportsZip() {
        val temp = Files.createTempDirectory("projects-list").toFile()
        try {
            val home = temp.resolve("home")
            val p = Projects.create(home, "alpha")
            p.resolve("src").mkdirs()
            p.resolve("src/main.kt").writeText("fun main() {}\n")
            p.resolve(".git").mkdirs()
            val listed = Projects.list(home)
            assertEquals(1, listed.size)
            assertEquals("alpha", listed[0].name)
            assertEquals(2, listed[0].fileCount)
            assertTrue(listed[0].hasGit)
            val zip = Projects.zip(p, temp.resolve("alpha.zip"))
            ZipFile(zip).use { zf ->
                val names = zf.entries().toList().map { it.name }.toSet()
                assertTrue("alpha/README.md" in names)
                assertTrue("alpha/src/main.kt" in names)
            }
        } finally {
            temp.deleteRecursively()
        }
    }
}
