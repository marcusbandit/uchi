package com.marcusrosado.uchi

import com.marcusrosado.uchi.data.BrokenApk
import com.marcusrosado.uchi.data.Peek
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Compares with Android's own tools, on every APK in the folder UCHI_APKS names. */
class PeekTest {
    private val apks = System.getenv("UCHI_APKS")?.let { File(it).listFiles { f -> f.extension == "apk" } }.orEmpty()
    private val tools = File(System.getenv("ANDROID_HOME") ?: "", "build-tools").listFiles()?.maxOrNull()

    private fun run(vararg command: String): String {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start()
        return p.inputStream.bufferedReader().readText().also { p.waitFor(30, TimeUnit.SECONDS) }
    }

    @Test fun `reads what aapt and apksigner read`() {
        assumeTrue(apks.isNotEmpty() && tools != null)
        for (apk in apks) RandomAccessFile(apk, "r").use { file ->
            var read = 0L
            val facts = Peek.facts(apk.length()) { from, count ->
                read += count
                ByteArray(count).also { file.seek(from); file.readFully(it) }
            }
            val badging = run("$tools/aapt2", "dump", "badging", apk.path)
            fun said(pattern: String) = Regex(pattern).find(badging)?.groupValues?.get(1)
            assertEquals(apk.name, said("package: name='([^']*)'"), facts.pkg)
            assertEquals(apk.name, said("versionCode='([^']*)'"), facts.code.toString())
            assertEquals(apk.name, said("versionName='([^']*)'"), facts.version)
            assertEquals(apk.name, said("(?:minSdkVersion|sdkVersion):'([^']*)'"), facts.minSdk.toString())
            assertEquals(apk.name, said("native-code: (.*)")?.split(' ')?.map { it.trim('\'') }?.toSet().orEmpty(), facts.abis)
            val certificates = Regex("certificate SHA-256 digest: (\\w+)").findAll(run("$tools/apksigner", "verify", "--print-certs", apk.path)).map { it.groupValues[1] }.toSet()
            assertEquals(apk.name, certificates, facts.signers)
            assertTrue("${apk.name} read $read bytes", read < 1_500_000 || read <= apk.length())
            println("${apk.name}: $facts, $read of ${apk.length()} bytes")
        }
    }

    @Test fun `a manifest that does not unpack is a broken file, not a broken connection`() {
        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use {
                it.putNextEntry(ZipEntry("AndroidManifest.xml"))
                it.write(ByteArray(5000) { i -> (i * 31 % 97).toByte() })
            }
        }.toByteArray()
        // Right behind the entry's own header, where the packed bytes are.
        for (i in 49..80) zip[i] = -1
        assertThrows(BrokenApk::class.java) { Peek.facts(zip.size.toLong()) { from, count -> zip.copyOfRange(from.toInt(), from.toInt() + count) } }
    }
}
