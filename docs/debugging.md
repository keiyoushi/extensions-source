# Debugging

## Android Debugger

Logs (`Log.d`, OkHttp logs) are usually faster for scraping bugs than the debugger.

<details><summary>Attaching the debugger</summary>

> [!IMPORTANT]
> With a release or beta build of the app (not one you built from source with debug enabled), the device must be
> rooted. On an emulator, pick a profile **without Google Play**.

Build and run the extension as in [Running](setup.md#running). Android Studio's `Debug 'module.name'` doesn't work; once the
extension is installed and the app is running, use `Attach Debugger to Android Process`, check `Show all processes`,
select `app.mihon.dev` and press OK.

</details>

## Logs

Logs printed by the extension show up in the [`Logcat`](https://developer.android.com/studio/debug/am-logcat) panel of
Android Studio.

## Inspecting network calls

Filter Logcat by the `OkHttpClient` tag to see each call (HTTP 404, 429, missing chapters). The app logs them only
with More → Settings → Advanced → Verbose logging enabled, followed by an app restart.

Android Studio's Network Inspector (App Inspection tool window) shows the same requests in a GUI: follow the
[official documentation](https://developer.android.com/studio/debug/network-profiler) and select the app's package
name in the process list.

## Using external network inspecting tools

For request and response bodies, route the source through a proxy such as `mitmproxy`.

### Set up your proxy server

The steps use [mitmproxy](https://mitmproxy.org/); Charles, Burp Suite or Fiddler work the same way. Install it with
one of the [official installation methods](https://docs.mitmproxy.org/stable/overview-installation/) (not
`sudo pip`) and run `mitmweb`, or use the Docker image:

```bash
$ docker run --rm -it -p 8080:8080 \
    -p 127.0.0.1:8081:8081 \
    --web-host 0.0.0.0 \
    mitmproxy/mitmproxy mitmweb
```

The web interface is at <http://127.0.0.1:8081>.

### OkHttp proxy setup

Sources use HTTPS, so the proxy needs certificate verification turned off.

> [!CAUTION]
> This code disables certificate and hostname verification. Use it **only** in a local debug build and **remove it**
> before opening a Pull Request.

<details><summary>Proxy and trust-all client for the source class</summary>

```kotlin
package eu.kanade.tachiyomi.extension.en.mysource

import android.annotation.SuppressLint
import keiyoushi.annotation.Source
import keiyoushi.source.KeiSource
import okhttp3.OkHttpClient
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

@Source
abstract class MySource : KeiSource() {
    private fun OkHttpClient.Builder.ignoreAllSSLErrors(): OkHttpClient.Builder {
        val naiveTrustManager = @SuppressLint("CustomX509TrustManager")
        object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(certs: Array<X509Certificate>, authType: String) = Unit
            override fun checkServerTrusted(certs: Array<X509Certificate>, authType: String) = Unit
        }

        val insecureSocketFactory = SSLContext.getInstance("TLSv1.2").apply {
            val trustAllCerts = arrayOf<TrustManager>(naiveTrustManager)
            init(null, trustAllCerts, SecureRandom())
        }.socketFactory

        sslSocketFactory(insecureSocketFactory, naiveTrustManager)
        hostnameVerifier { _, _ -> true }
        return this
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder =
        ignoreAllSSLErrors()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("10.0.2.2", 8080)))
}
```

`10.0.2.2` is the host's loopback address from the Android emulator; on a phone, or if the app can't connect to
`10.0.2.2:8080`, use the host's LAN address.

</details>

The source's requests and responses then show up in `mitmweb`.
