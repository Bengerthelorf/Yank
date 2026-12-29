package homes.snaix.app.yank.domain.model

import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal class HubRef private constructor(val id: String, val revision: String) {
    val display get() = if (revision == "main") id else "$id@$revision"

    fun url(file: ModelFile) = URL("https://huggingface.co/$id/resolve/$revision/yank/" + file.name)

    companion object {
        private val name = Regex("[a-zA-Z0-9_][a-zA-Z0-9._-]{0,95}")
        private val commit = Regex("[0-9a-fA-F]{40}")
        fun parse(value: String): HubRef? {
            val clean = value.trim().removePrefix("https://huggingface.co/").trimEnd('/')
            val id = clean.substringBefore('@')
            val rev = clean.substringAfter('@', "main")
            val parts = id.split('/')
            if (parts.size != 2 || parts.any { !name.matches(it) || it.endsWith('.') ||
                    it.endsWith('-') || ".." in it || "--" in it || it.endsWith(".git") }) return null
            if (rev != "main" && !commit.matches(rev)) return null
            return HubRef(id, rev.lowercase())
        }
    }
}

/** Anonymous model GET requests only. Never reuse the user's VLM client or its credentials. */
internal class HuggingFaceSource(
    private val repo: HubRef,
    private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpsURLConnection },
) : ModelSource {
    override fun fetch(file: ModelFile, offset: Long): ModelStream {
        var url = if (file == OnnxEngine.archive) OnnxEngine.url else repo.url(file)
        repeat(6) {
            val host = url.host.lowercase()
            if (url.protocol != "https" || url.userInfo != null || url.port !in listOf(-1, 443) ||
                !(host == "huggingface.co" || host.endsWith(".huggingface.co") || host.endsWith(".hf.co"))) {
                throw ModelFailure(ModelError.REPOSITORY)
            }
            val connection = connect(url)
            var handedOff = false
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
                val status = connection.responseCode
                when (status) {
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: throw ModelFailure(ModelError.REPOSITORY)
                        url = URL(url, location)
                    }
                    200, 206 -> {
                        val start = if (status == 206) offset else 0L
                        val length = connection.contentLengthLong
                        if (length >= 0 && length != file.size - start) throw ModelFailure(ModelError.INTEGRITY)
                        if (status == 206) {
                            val range = "bytes $start-" + (file.size - 1) + "/" + file.size
                            if (range != connection.getHeaderField("Content-Range")) throw ModelFailure(ModelError.INTEGRITY)
                        }
                        val body = ModelStream(connection.inputStream, start, connection::disconnect)
                        handedOff = true
                        return body
                    }
                    408, 429, in 500..599 -> throw ModelFailure(ModelError.NETWORK)
                    else -> throw ModelFailure(ModelError.REPOSITORY)
                }
            } finally {
                if (!handedOff) connection.disconnect()
            }
        }
        throw ModelFailure(ModelError.REPOSITORY)
    }
}
