package com.niconex.filevibes.fs

import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Trusts what the system trusts, plus the one certificate the user accepted for this server: home servers mostly sign
 * their own. After a refusal, [refused] says which certificate it was.
 */
class Tls(private val accepted: String?) : X509TrustManager {
    @Volatile var refused: String? = null
        private set

    private val system = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val print = fingerprint(chain[0])
        if (print == accepted) return
        try {
            system.checkServerTrusted(chain, authType)
        } catch (e: CertificateException) {
            refused = print
            throw e
        }
    }

    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
    override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers

    val context: SSLContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@Tls), null) }
    val sockets: SSLSocketFactory = context.socketFactory

    fun hosts(fallback: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier()) = HostnameVerifier { host, session ->
        val print = fingerprint(session.peerCertificates[0] as X509Certificate)
        print == accepted || fallback.verify(host, session).also { if (!it) refused = print }
    }

    /** [e], or the question to ask the user when a certificate was what stopped the connection. */
    fun explain(e: Exception): Exception {
        val print = refused
        refused = null
        val tls = generateSequence<Throwable>(e) { it.cause }.any { it is SSLException || it is CertificateException }
        return if (print != null && tls) UntrustedServer(print, changed = accepted != null) else e
    }

    private fun fingerprint(cert: X509Certificate) =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }
}
