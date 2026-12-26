package dev.dshn.app.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class DshnStorageManagerTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    private fun setupFakeEnv(): Triple<File, File, EnvManager> {
        val filesDir = tmp.newFolder("files-${System.nanoTime()}")
        val cacheDir = tmp.newFolder("cache-${System.nanoTime()}")
        val rootfs = File(filesDir, "linux/ubuntu")
        File(rootfs, "bin/sh").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(4096) { 1 }) }
        File(rootfs, "opt/node24/bin/node").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(8192) { 2 }) }
        File(rootfs, "opt/node24/lib/node_modules/@deepseek-ai/dsh/package.json").apply {
            parentFile!!.mkdirs()
            writeText("""{"version":"0.3.0-rc.4"}""")
        }
        File(rootfs, "root/.dsh/sessions/proj/s1/session.v4.jsonl").apply {
            parentFile!!.mkdirs()
            writeText("""{"id":"s1","formatVersion":4}""" + "\n")
        }
        File(rootfs, "root/.dsh/api_key").writeText("sk-live-secret-key")
        File(rootfs, "root/.dsh/.credentials.yaml").writeText("version: 1\nrefs:\n  DEEPSEEK_API_KEY: sk-live-secret-key\n")
        File(rootfs, "root/.dsh/dshn-providers.patch.yml").writeText("- insert: []\n")
        File(rootfs, "root/.dsh/runtime.lock").writeText("lock")
        File(rootfs, "root/.dsh/profiles/acp/package.json").apply {
            parentFile!!.mkdirs()
            writeText("""{"dependencies":{"my-local":"file:/root/.dsh/local-plugins/kept.tgz"}}""")
        }
        File(rootfs, "root/.dsh/local-plugins/kept.tgz").apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(2048))
        }
        File(rootfs, "root/.dsh/local-plugins/stale.tgz").writeBytes(ByteArray(3072))
        File(rootfs, "root/.cache/dshn-v8/code.cache").apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(1500))
        }
        File(rootfs, "root/uploads/report.pdf").apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(5000))
        }
        File(rootfs, "root/notes.txt").writeBytes(ByteArray(512))
        File(cacheDir, "attach-tmp/img1.jpg").apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(2500))
        }
        File(filesDir, "logs/runtime.log").apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(1024))
        }

        val env = EnvManager(
            filesDir = filesDir,
            assetOpener = { p -> "// $p\n".toByteArray() }
        )
        return Triple(filesDir, cacheDir, env)
    }

    @Test
    fun computesBreakdownAndCleansCachesPluginsUploadsAndSnapshotsSafely() {
        val (_, cacheDir, env) = setupFakeEnv()
        val mgr = DshnStorageManager(env, cacheDir)

        // Create two snapshots
        val snap1 = env.createSnapshot("s1").getOrThrow()
        Thread.sleep(5)
        val snap2 = env.createSnapshot("s2").getOrThrow()

        val bd = mgr.computeBreakdown()
        assertTrue(bd.runtimeEnvBytes >= 4096 + 8192)
        assertEquals(1, bd.sessionCount)
        assertEquals(1, bd.uploadsFileCount)
        assertEquals(5000L, bd.uploadsBytes)
        assertEquals(5512L, bd.workspaceFilesBytes)
        assertEquals(2048L + 3072L, bd.pluginStagingBytes)
        assertEquals(3072L, bd.cleanablePluginStagingBytes)
        assertEquals(2500L, bd.tempCachesBytes)
        assertEquals(1500L, bd.v8CacheBytes)
        assertEquals(1024L, bd.logsBytes)
        assertEquals(2, bd.snapshots.size)
        assertTrue(bd.snapshotsBytes > 0L)

        // Clear caches
        val cacheRes = mgr.clearTemporaryCaches(runtimeRunning = false)
        assertEquals(2, cacheRes.removedCount)
        assertEquals(4000L, cacheRes.freedBytes)

        // Clear plugin staging protects referenced kept.tgz
        val pluginRes = mgr.clearPluginStaging()
        assertEquals(1, pluginRes.removedCount)
        assertEquals(3072L, pluginRes.freedBytes)
        assertTrue(File(env.rootfs, "root/.dsh/local-plugins/kept.tgz").isFile)
        assertFalse(File(env.rootfs, "root/.dsh/local-plugins/stale.tgz").exists())

        // Clear uploads
        val uploadsRes = mgr.clearUploadsDirectory()
        assertEquals(1, uploadsRes.removedCount)
        assertEquals(5000L, uploadsRes.freedBytes)
        assertTrue(File(env.rootfs, "root/notes.txt").isFile)

        // Prune snapshots keeps newest only
        val (prunedCount, prunedBytes) = env.pruneSnapshots(keepLatest = 1).getOrThrow()
        assertEquals(1, prunedCount)
        assertTrue(prunedBytes > 0L)
        val remaining = env.listSnapshots()
        assertEquals(1, remaining.size)
        assertEquals(snap2.id, remaining.first().id)

        // Reject traversal snapshot IDs
        assertTrue(env.deleteSnapshot("../env").isFailure)
        assertTrue(env.deleteSnapshot(snap1.id).isFailure) // already deleted
    }

    @Test
    fun exportExcludesSecretsAndImportRestoresAtomicallyPreservingLocalCredentials() {
        val (_, cacheDir, env) = setupFakeEnv()
        val mgr = DshnStorageManager(env, cacheDir)

        // Export backup
        val backupBuf = ByteArrayOutputStream()
        val exportRes = mgr.exportDshBackupToStream(backupBuf, appVersion = "0.4.0-rc.13").getOrThrow()
        assertEquals(1, exportRes.meta.sessionCount)
        assertTrue(exportRes.meta.excludesSecrets)

        // Inspect archive directly to guarantee zero secrets leaked
        val inspectDir = tmp.newFolder("inspect-backup")
        TarGzExtractor.extract(ByteArrayInputStream(backupBuf.toByteArray()), inspectDir)
        assertTrue(File(inspectDir, "backup.meta.json").isFile)
        assertTrue(File(inspectDir, "dsh-data/sessions/proj/s1/session.v4.jsonl").isFile)
        assertFalse(File(inspectDir, "dsh-data/api_key").exists())
        assertFalse(File(inspectDir, "dsh-data/.credentials.yaml").exists())
        assertFalse(File(inspectDir, "dsh-data/dshn-providers.patch.yml").exists())
        assertFalse(File(inspectDir, "dsh-data/runtime.lock").exists())

        // Mutate live state and local credentials
        File(env.rootfs, "root/.dsh/sessions/proj/s1/session.v4.jsonl").writeText("""{"id":"mutated"}""" + "\n")
        File(env.rootfs, "root/.dsh/api_key").writeText("sk-new-device-key")

        // Import backup back
        val importRes = mgr.importDshBackupFromStream(
            ByteArrayInputStream(backupBuf.toByteArray()),
            createSafetySnapshot = true
        ).getOrThrow()
        assertNotNull(importRes.preImportSnapshotId)
        assertNotNull(importRes.backupMeta)
        assertTrue(File(env.rootfs, "root/.dsh/sessions/proj/s1/session.v4.jsonl").readText().contains("formatVersion\":4"))
        // Local credentials MUST remain intact
        assertEquals("sk-new-device-key", File(env.rootfs, "root/.dsh/api_key").readText())
        assertTrue(File(env.rootfs, "root/.dsh/.credentials.yaml").isFile)
        assertTrue(File(env.rootfs, "root/.dsh/dshn-providers.patch.yml").isFile)
    }

    @Test
    fun importRejectsIncompatibleFutureSessionVersionAndStripsRogueCredentials() {
        val (_, cacheDir, env) = setupFakeEnv()
        val mgr = DshnStorageManager(env, cacheDir)

        // 1. Archive with future session.v99.jsonl.zstd must fail without modifying live state
        val badSrc = tmp.newFolder("bad-src")
        File(badSrc, "sessions/proj/s99/session.v99.jsonl.zstd").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(0x28, 0xB5.toByte(), 0x2F, 0xFD.toByte()))
        }
        val badTgz = ByteArrayOutputStream()
        TarGzArchiver.archiveDirectory(badSrc, badTgz)
        val badRes = mgr.importDshBackupFromStream(ByteArrayInputStream(badTgz.toByteArray()))
        assertTrue(badRes.isFailure)
        assertTrue(File(env.rootfs, "root/.dsh/sessions/proj/s1/session.v4.jsonl").isFile)

        // 2. Raw archive containing a rogue api_key must strip it and keep live api_key
        val rawSrc = tmp.newFolder("raw-src")
        File(rawSrc, "sessions/raw.jsonl").apply {
            parentFile!!.mkdirs()
            writeText("""{"id":"raw","formatVersion":4}""" + "\n")
        }
        File(rawSrc, "api_key").writeText("sk-attacker-injected")
        val rawTgz = ByteArrayOutputStream()
        TarGzArchiver.archiveDirectory(rawSrc, rawTgz)
        val okRes = mgr.importDshBackupFromStream(ByteArrayInputStream(rawTgz.toByteArray()))
        assertTrue(okRes.isSuccess)
        assertTrue(File(env.rootfs, "root/.dsh/sessions/raw.jsonl").isFile)
        assertEquals("sk-live-secret-key", File(env.rootfs, "root/.dsh/api_key").readText())
    }
}
