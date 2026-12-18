package eu.kanade.tachiyomi.extension.ru.rutoki

import android.annotation.SuppressLint
import okhttp3.OkHttpClient
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** Trusts the system roots plus [certificate], a root missing from older Android trust stores */
fun OkHttpClient.Builder.trustExtraRoot(certificate: InputStream): OkHttpClient.Builder {
    val system = trustManager(null)
    val root = certificate.use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
    val extra = trustManager(
        KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null)
            setCertificateEntry("extra-root", root)
        },
    )
    val combined =
        @SuppressLint("CustomX509TrustManager")
        object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                try {
                    system.checkServerTrusted(chain, authType)
                } catch (e: CertificateException) {
                    extra.checkServerTrusted(chain, authType)
                }
            }

            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + extra.acceptedIssuers
        }
    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(combined), null) }
    return sslSocketFactory(context.socketFactory, combined)
}

private fun trustManager(keyStore: KeyStore?): X509TrustManager = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    .apply { init(keyStore) }
    .trustManagers
    .first { it is X509TrustManager } as X509TrustManager
