package com.mangatranslator.app.core

import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress

/**
 * Security boundary for all HTTP requests:
 * - Public internet hosts (Gemini, OpenAI, remote servers) MUST use HTTPS.
 * - Cleartext HTTP is allowed ONLY for loopback (localhost / 127.0.0.1 / 10.0.2.2)
 *   or RFC-1918 private LAN addresses so users can connect to a self-hosted PC GPU
 *   running manga-image-translator on their home Wi-Fi.
 */
class LanSecurityInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (!url.isHttps) {
            val host = url.host
            if (!isLoopbackOrPrivateLan(host)) {
                throw IOException(
                    "Cleartext HTTP blocked for public host '$host'. Use HTTPS (or run a self-hosted backend on a local LAN IP / localhost)."
                )
            }
        }
        return chain.proceed(request)
    }

    companion object {
        fun isLoopbackOrPrivateLan(host: String): Boolean {
            if (host.equals("localhost", ignoreCase = true) ||
                host == "127.0.0.1" ||
                host == "10.0.2.2" ||
                host.endsWith(".local", ignoreCase = true)
            ) {
                return true
            }
            return try {
                val addr = InetAddress.getByName(host)
                addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress
            } catch (_: Exception) {
                false
            }
        }
    }
}
