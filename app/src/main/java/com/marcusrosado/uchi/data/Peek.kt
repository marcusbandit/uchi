package com.marcusrosado.uchi.data

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import kotlinx.serialization.Serializable

/** What an APK says about itself: enough to know whether it can go over the copy on the phone. */
@Serializable
data class Facts(
    val pkg: String,
    val code: Long,
    val version: String,
    val minSdk: Int = 1,
    /** Empty when it has no native code and runs on anything. */
    val abis: Set<String> = emptySet(),
    /** Hardware it refuses to run without. */
    val needs: Set<String> = emptySet(),
    /** SHA-256 of each signing certificate. Empty when only the old jar signature is there. */
    val signers: Set<String> = emptySet(),
    val label: String? = null,
)

/** The file is not an APK that can be read, and asking again will not help. */
class BrokenApk(why: String, cause: Throwable? = null) : IOException(why, cause)

/** Part of a file: [count] bytes from [from]. */
fun interface Slice {
    fun read(from: Long, count: Int): ByteArray
}

/**
 * Reads the facts out of an APK by looking at a few parts of it. A zip keeps its index at the end,
 * the signature stands right before that index, and the manifest is one small entry. So the last
 * 128 KB and one more read answer everything, whatever the APK weighs.
 */
object Peek {
    private const val TAIL = 128 * 1024

    fun facts(size: Long, slice: Slice): Facts = try {
        read(size, slice)
    } catch (e: RuntimeException) {
        // A broken file has offsets that lead nowhere.
        throw BrokenApk("Broken APK", e)
    }

    private fun read(size: Long, slice: Slice): Facts {
        val file = Tail(size, slice)
        val end = file.tail.lastIndexOfInt(0x06054b50)
        if (end < 0) throw BrokenApk("Not a zip file")
        val eocd = file.tail.little(end)
        val indexSize = eocd.getInt(12)
        val indexAt = eocd.getInt(16).toLong() and 0xffffffffL
        val index = file.read(indexAt, indexSize).little()

        var manifest: Entry? = null
        val abis = mutableSetOf<String>()
        while (index.remaining() >= 46 && index.getInt(index.position()) == 0x02014b50) {
            val p = index.position()
            val nameSize = index.getShort(p + 28).toInt() and 0xffff
            val rest = (index.getShort(p + 30).toInt() and 0xffff) + (index.getShort(p + 32).toInt() and 0xffff)
            val name = String(index.array(), p + 46, nameSize, Charsets.UTF_8)
            if (name == "AndroidManifest.xml") {
                manifest = Entry(index.getInt(p + 42).toLong() and 0xffffffffL, index.getInt(p + 20), index.getShort(p + 10).toInt())
            }
            if (name.startsWith("lib/") && name.endsWith(".so")) abis += name.split('/')[1]
            index.position(p + 46 + nameSize + rest)
        }
        val xml = file.entry(manifest ?: throw BrokenApk("No manifest"))
        return Manifest.read(xml).copy(abis = abis, signers = signers(file, indexAt))
    }

    private class Entry(val at: Long, val packed: Int, val method: Int)

    /** The end of the file is read once and answers every read that falls inside it. */
    private class Tail(size: Long, private val slice: Slice) {
        private val from = (size - TAIL).coerceAtLeast(0)
        val tail: ByteArray = slice.read(from, (size - from).toInt())

        fun read(at: Long, count: Int): ByteArray {
            if (at < 0 || count < 0 || count > 64 * 1024 * 1024) throw BrokenApk("Broken APK")
            if (at < from) return slice.read(at, count)
            val i = (at - from).toInt()
            return tail.copyOfRange(i, i + count)
        }

        fun entry(e: Entry): ByteArray {
            // Aligned entries carry padding in their own header, which the index does not count.
            val guess = 30 + 64 + 4096 + e.packed
            val room = (from + tail.size - e.at).coerceAtMost(guess.toLong()).toInt()
            val raw = read(e.at, room).little()
            val skip = 30 + (raw.getShort(26).toInt() and 0xffff) + (raw.getShort(28).toInt() and 0xffff)
            val data = if (skip + e.packed <= room) raw.array().copyOfRange(skip, skip + e.packed) else read(e.at + skip, e.packed)
            if (e.method == 0) return data
            return try {
                InflaterInputStream(ByteArrayInputStream(data), Inflater(true)).readBytes()
            } catch (e: IOException) {
                // It is all here already, so this is the file and not the network.
                throw BrokenApk("Broken manifest", e)
            }
        }
    }

    private fun signers(file: Tail, indexAt: Long): Set<String> {
        if (indexAt < 32) return emptySet()
        val foot = file.read(indexAt - 24, 24)
        if (String(foot, 8, 16, Charsets.US_ASCII) != "APK Sig Block 42") return emptySet()
        val size = foot.little().getLong(0)
        val block = file.read(indexAt - size, (size - 24).toInt()).little()
        val found = mutableMapOf<Int, ByteBuffer>()
        while (block.remaining() >= 12) {
            val length = block.getLong()
            val pair = block.part(length.toInt())
            val id = pair.getInt()
            found[id] = pair.slice().order(ByteOrder.LITTLE_ENDIAN)
        }
        // The newest scheme is the one Android goes by.
        val scheme = found[0x1b93ad61] ?: found[0xf05368c0.toInt()] ?: found[0x7109871a] ?: return emptySet()
        val signers = scheme.lengthPrefixed()
        val out = mutableSetOf<String>()
        while (signers.hasRemaining()) {
            val signed = signers.lengthPrefixed().lengthPrefixed()
            signed.lengthPrefixed() // digests
            val certificate = signed.lengthPrefixed().lengthPrefixed()
            out += ByteArray(certificate.remaining()).also(certificate::get).sha256()
        }
        return out
    }

    private fun ByteBuffer.lengthPrefixed() = part(getInt())

    private fun ByteBuffer.part(length: Int): ByteBuffer {
        if (length < 0 || length > remaining()) throw BrokenApk("Broken signature")
        val part = slice(position(), length).order(ByteOrder.LITTLE_ENDIAN)
        position(position() + length)
        return part
    }
}

/** Android's binary XML, read only as far as the manifest's facts need. */
private object Manifest {
    private const val NAME = 0x01010003
    private const val LABEL = 0x01010001
    private const val MIN_SDK = 0x0101020c
    private const val CODE = 0x0101021b
    private const val VERSION = 0x0101021c
    private const val REQUIRED = 0x0101028e
    private const val CODE_MAJOR = 0x01010576

    fun read(xml: ByteArray): Facts {
        val b = xml.little()
        var strings = emptyList<String>()
        var ids = IntArray(0)
        var facts = Facts("", 0, "")
        val needs = mutableSetOf<String>()
        var at = b.getShort(2).toInt()
        while (at + 8 <= xml.size) {
            val type = b.getShort(at).toInt()
            val head = b.getShort(at + 2).toInt()
            val size = b.getInt(at + 4)
            if (size < 8) break
            when (type) {
                0x0001 -> strings = strings(b, at)
                0x0180 -> ids = IntArray((size - head) / 4) { b.getInt(at + head + it * 4) }
                0x0102 -> {
                    val body = at + head
                    val element = strings.getOrNull(b.getInt(body + 4))
                    val start = body + b.getShort(body + 8)
                    val step = b.getShort(body + 10).toInt()
                    val attributes = List(b.getShort(body + 12).toInt()) { i ->
                        val p = start + i * step
                        val name = b.getInt(p + 4)
                        Attribute(ids.getOrElse(name) { 0 }, strings.getOrElse(name) { "" }, b.get(p + 15).toInt(), b.getInt(p + 16))
                    }
                    fun attribute(id: Int) = attributes.firstOrNull { it.id == id }
                    fun Attribute?.text() = this?.takeIf { it.type == 3 }?.let { strings.getOrNull(it.data) }
                    when (element) {
                        "manifest" -> facts = facts.copy(
                            pkg = attributes.firstOrNull { it.name == "package" }.text().orEmpty(),
                            code = ((attribute(CODE_MAJOR)?.data ?: 0).toLong() shl 32) or ((attribute(CODE)?.data ?: 0).toLong() and 0xffffffffL),
                            version = attribute(VERSION).text().orEmpty(),
                        )
                        "uses-sdk" -> facts = facts.copy(minSdk = attribute(MIN_SDK)?.takeIf { it.type == 0x10 }?.data ?: 1)
                        "uses-feature" -> if (attribute(REQUIRED)?.data != 0) attribute(NAME).text()?.let(needs::add)
                        "application" -> facts = facts.copy(label = attribute(LABEL).text())
                    }
                }
            }
            at += size
        }
        if (facts.pkg.isEmpty()) throw BrokenApk("No package name")
        return facts.copy(needs = needs)
    }

    private class Attribute(val id: Int, val name: String, val type: Int, val data: Int)

    private fun strings(b: ByteBuffer, at: Int): List<String> {
        val count = b.getInt(at + 8)
        val utf8 = b.getInt(at + 16) and 0x100 != 0
        val head = b.getShort(at + 2).toInt()
        val base = at + b.getInt(at + 20)
        return List(count) { i ->
            var p = base + b.getInt(at + head + i * 4)
            if (utf8) {
                fun length(): Int {
                    val first = b.get(p++).toInt() and 0xff
                    return if (first and 0x80 == 0) first else ((first and 0x7f) shl 8) or (b.get(p++).toInt() and 0xff)
                }
                length() // in characters
                val bytes = length()
                String(b.array(), p, bytes, Charsets.UTF_8)
            } else {
                fun short() = (b.getShort(p).toInt() and 0xffff).also { p += 2 }
                val first = short()
                val length = if (first and 0x8000 == 0) first else ((first and 0x7fff) shl 16) or short()
                String(b.array(), p, length * 2, Charsets.UTF_16LE)
            }
        }
    }
}

private fun ByteArray.little(at: Int = 0): ByteBuffer =
    (if (at == 0) ByteBuffer.wrap(this) else ByteBuffer.wrap(this, at, size - at).slice()).order(ByteOrder.LITTLE_ENDIAN)

private fun ByteArray.lastIndexOfInt(value: Int): Int {
    val b = little()
    for (i in size - 22 downTo 0) if (b.getInt(i) == value) return i
    return -1
}

@OptIn(ExperimentalStdlibApi::class)
fun ByteArray.sha256(): String = MessageDigest.getInstance("SHA-256").digest(this).toHexString()
