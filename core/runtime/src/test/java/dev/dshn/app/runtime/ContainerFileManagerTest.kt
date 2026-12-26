package dev.dshn.app.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class ContainerFileManagerTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    private fun setup(): Triple<File, File, ContainerFileManager> {
        val rootfs = tmp.newFolder("rootfs")
        val workspace = tmp.newFolder("workspace")
        File(rootfs, "etc/passwd").apply { parentFile!!.mkdirs(); writeText("root:x:0:0") }
        File(rootfs, "root/hello.txt").apply { parentFile!!.mkdirs(); writeText("hello") }
        File(rootfs, "root/report.html").writeText("<h1>Report</h1>")
        File(rootfs, "root/.hidden").writeText("secret-dotfile")
        File(rootfs, "root/.dsh/api_key").apply { parentFile!!.mkdirs(); writeText("sk-secret") }
        File(rootfs, "root/.dsh/.credentials.yaml").writeText("DEEPSEEK_API_KEY: x")
        File(rootfs, "root/.dsh/dshn-providers.patch.yml").writeText("patch")
        File(rootfs, "root/.dsh/config.json").writeText("{}")
        File(workspace, "proj/readme.md").apply { parentFile!!.mkdirs(); writeText("# ws") }
        val mgr = ContainerFileManager(rootfsDir = rootfs, extraWorkspaceHostDirProvider = { workspace })
        return Triple(rootfs, workspace, mgr)
    }

    @Test
    fun listsConfinedDirectoriesAndHidesCredentialsEvenWithShowHidden() {
        val (_, _, mgr) = setup()

        val rootDefault = mgr.listDirectory("/root", showHidden = false).getOrThrow()
        assertEquals(listOf("hello.txt", "report.html"), rootDefault.map { it.name })
        assertTrue(rootDefault.first { it.name == "report.html" }.isHtmlPreviewable)
        assertFalse(rootDefault.first { it.name == "hello.txt" }.isHtmlPreviewable)

        val rootWithHidden = mgr.listDirectory("/root", showHidden = true).getOrThrow()
        assertTrue(rootWithHidden.any { it.name == ".dsh" && it.isDirectory && it.isProtectedAnchor })
        assertTrue(rootWithHidden.any { it.name == ".hidden" })

        val dshEntries = mgr.listDirectory("/root/.dsh", showHidden = true).getOrThrow()
        assertEquals(listOf("config.json"), dshEntries.map { it.name })

        val wsEntries = mgr.listDirectory("/mnt/workspace", showHidden = false).getOrThrow()
        assertEquals(listOf("proj"), wsEntries.map { it.name })
    }

    @Test
    fun blocksPathTraversalOutsideRootsAndSecretFiles() {
        val (_, _, mgr) = setup()
        val shareDir = tmp.newFolder("share")

        assertTrue(mgr.listDirectory("/etc").isFailure)
        assertTrue(mgr.listDirectory("/root/../etc").isFailure)
        assertTrue(mgr.exportToStream("/root/.dsh/api_key", ByteArrayOutputStream()).isFailure)
        assertTrue(mgr.exportToStream("/root/.dsh/.credentials.yaml", ByteArrayOutputStream()).isFailure)
        assertTrue(mgr.exportToStream("/root/.dsh/dshn-providers.patch.yml", ByteArrayOutputStream()).isFailure)
        assertTrue(mgr.stageForShare("/root/.dsh/api_key", shareDir).isFailure)
        assertTrue(mgr.deleteEntry("/root").isFailure)
        assertTrue(mgr.deleteEntry("/root/.dsh").isFailure)
        assertTrue(mgr.deleteEntry("/mnt/workspace").isFailure)
        assertTrue(mgr.renameEntry("/root/.dsh", "moved").isFailure)
    }

    @Test
    fun supportsCreateRenameImportExportShareAndDelete() {
        val (rootfs, _, mgr) = setup()
        val shareDir = tmp.newFolder("share-ok")

        val createdPath = mgr.createFolder("/root", "notes").getOrThrow()
        assertEquals("/root/notes", createdPath)
        assertTrue(File(rootfs, "root/notes").isDirectory)

        val imported = mgr.importFromStream(
            "/root/notes",
            "../evil/demo.txt",
            ByteArrayInputStream("content-1".toByteArray(Charsets.UTF_8))
        ).getOrThrow()
        assertFalse(imported.name.contains(".."))
        assertEquals(9L, imported.sizeBytes)

        // Duplicate import auto-dedupes
        val imported2 = mgr.importFromStream(
            "/root/notes",
            imported.name,
            ByteArrayInputStream("content-2".toByteArray(Charsets.UTF_8))
        ).getOrThrow()
        assertTrue(imported2.name.contains("(2)"))

        // Export stream matches content
        val exported = ByteArrayOutputStream()
        val copied = mgr.exportToStream(imported.containerPath, exported).getOrThrow()
        assertEquals(9L, copied)
        assertEquals("content-1", exported.toString(Charsets.UTF_8.name()))

        // Stage for share copies into cache dir
        val staged = mgr.stageForShare(imported.containerPath, shareDir).getOrThrow()
        assertEquals(shareDir.canonicalFile, staged.parentFile!!.canonicalFile)
        assertEquals("content-1", staged.readText(Charsets.UTF_8))

        // Rename & delete
        val renamed = mgr.renameEntry(imported.containerPath, "renamed.txt").getOrThrow()
        assertEquals("/root/notes/renamed.txt", renamed)
        val freed = mgr.deleteEntry("/root/notes").getOrThrow()
        assertTrue(freed >= 18L)
        assertFalse(File(rootfs, "root/notes").exists())
    }
}
