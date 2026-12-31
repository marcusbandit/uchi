package com.marcusrosado.uchi.data

import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

@Serializable
data class Repo(
    val name: String,
    @SerialName("full_name") val full: String,
    val private: Boolean = false,
    val fork: Boolean = false,
    val archived: Boolean = false,
    @SerialName("pushed_at") val pushed: String? = null,
    val topics: List<String> = emptyList(),
) {
    /** Its place in the kana table, which a topic such as `kana-ka` gives it. */
    val kana get() = topics.firstNotNullOfOrNull { t -> t.removePrefix("kana-").takeIf { it != t } }
}

@Serializable
data class Asset(
    val id: Long,
    val name: String,
    val size: Long,
    val digest: String? = null,
    val url: String,
    @SerialName("browser_download_url") val open: String,
    @SerialName("updated_at") val updated: String = "",
)

@Serializable
data class Release(
    @SerialName("tag_name") val tag: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("published_at") val published: String? = null,
    @SerialName("body_html") val notes: String? = null,
    @SerialName("html_url") val page: String,
    val assets: List<Asset> = emptyList(),
)

@Serializable
private data class User(val login: String)

/** GitHub said no to the token. */
open class BadToken(message: String = "GitHub refused the token") : IOException(message)

/** The token works, for somebody else's account. Uchi only has the owner's apps. */
class OtherAccount : BadToken("The token belongs to another account")

/** Too many questions for now. It answers again at [until]. */
class RateLimited(val until: Instant) : IOException("GitHub rate limit")

/** The few questions Uchi has for GitHub. Without a [token] it sees what everyone sees. */
class GitHub(private val token: String?, private val owner: String, private val api: String = "https://api.github.com") {
    /** Whose token it is, which can only be the owner. */
    suspend fun login(): String = ask("user") { json.decodeFromString<User>(it).login }.also { if (!it.equals(owner, ignoreCase = true)) throw OtherAccount() }

    /** Every repository of the owner, the private ones too when the token may see them. */
    suspend fun repos(): List<Repo> = buildList {
        var page = 1
        while (true) {
            val path = if (token != null) "user/repos?affiliation=owner" else "users/$owner/repos?type=owner"
            val some = ask("$path&per_page=100&page=${page++}") { json.decodeFromString<List<Repo>>(it) }
            addAll(some)
            if (some.size < 100) break
        }
    }

    suspend fun repo(name: String): Repo = ask("repos/$name") { json.decodeFromString<Repo>(it) }

    /** Newest first. Drafts come before everything else for whoever may see them, so it goes on until there are enough others. */
    suspend fun releases(repo: String): List<Release> {
        val out = mutableListOf<Release>()
        var page = 1
        while (true) {
            val some = ask("repos/$repo/releases?per_page=40&page=${page++}") { json.decodeFromString<List<Release>>(it) }
            out += some.filter { !it.draft }
            if (out.size >= 40 || some.size < 40) return out
        }
    }

    /** Opens the file, or [range] of it. A private file is only handed out by the API. */
    suspend fun open(asset: Asset, private: Boolean, range: LongRange? = null): Response {
        val request = Request.Builder().url(if (private) asset.url else asset.open)
            .header("Accept", "application/octet-stream")
            .apply {
                if (private && token != null) header("Authorization", "Bearer $token")
                if (range != null) header("Range", "bytes=${range.first}-${range.last}")
            }.build()
        return client.newCall(request).answer().orThrow()
    }

    suspend fun facts(asset: Asset, private: Boolean): Facts {
        // The first answer comes from where GitHub keeps the file. Later parts are read there directly.
        val size = asset.size
        val first = open(asset, private, 0L..0L)
        val place = first.use { it.request.url }
        return withContext(Dispatchers.IO) {
            Peek.facts(size) { from, count ->
                val part = Request.Builder().url(place).header("Range", "bytes=$from-${from + count - 1}").build()
                client.newCall(part).execute().orThrow().use {
                    if (it.code != 206) throw IOException("No partial reads")
                    it.body.bytes()
                }
            }
        }
    }

    private suspend fun <T> ask(path: String, read: (String) -> T): T {
        val request = Request.Builder().url("$api/$path")
            // "full" adds the release notes as HTML.
            .header("Accept", "application/vnd.github.full+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        val answer = client.newCall(request).answer().orThrow()
        return withContext(Dispatchers.IO) { read(answer.use { it.body.string() }) }
    }

    private fun Response.orThrow(): Response {
        if (isSuccessful) return this
        close()
        val limited = code == 429 || (code == 403 && (header("x-ratelimit-remaining") == "0" || header("retry-after") != null))
        throw when {
            limited -> RateLimited(
                header("retry-after")?.toLongOrNull()?.let { Instant.now().plusSeconds(it) }
                    ?: Instant.ofEpochSecond(header("x-ratelimit-reset")?.toLongOrNull() ?: (System.currentTimeMillis() / 1000 + 3600)),
            )
            code == 401 -> BadToken()
            else -> IOException("GitHub answered $code")
        }
    }

    companion object {
        val json = Json { ignoreUnknownKeys = true }

        private val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { it.proceed(it.request().newBuilder().header("User-Agent", "Uchi").build()) }
            .build()

        private suspend fun Call.answer(): Response = suspendCancellableCoroutine { wait ->
            wait.invokeOnCancellation { cancel() }
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = wait.resumeWithException(e)
                override fun onResponse(call: Call, response: Response) = wait.resume(response) { _, late, _ -> late.close() }
            })
        }
    }
}
