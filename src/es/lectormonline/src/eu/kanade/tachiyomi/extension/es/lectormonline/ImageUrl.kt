package eu.kanade.tachiyomi.extension.es.lectormonline

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

// The site reader's image url rule: retired hosts moved to their mirrors, Ikigai images through the site's proxy.
fun readerImageUrl(url: String, baseUrl: String): String {
    val site = baseUrl.toHttpUrl()
    val image = site.resolve(url)!!
    return when {
        image.host.endsWith(".1ikvisim.site") -> site.ikigaiProxy(image)
        image.host.endsWith(".ikigaimangas.cloud") -> {
            val isImg3 = image.encodedPath.startsWith("/series/") ||
                image.encodedPath.startsWith("/posts/") ||
                image.host.substringBefore(".") in IMG3_HOSTS
            site.ikigaiProxy(image.withHost(if (isImg3) "img3.1ikvisim.site" else "img2.1ikvisim.site"))
        }
        image.host == "media.imagesolymp.xyz" -> image.withHost("img.imolbl1.site").toString()
        image.host == "api.${site.host}" && image.encodedPath.startsWith("/covers/") -> image.withHost(site.host).toString()
        else -> image.toString()
    }
}

private fun HttpUrl.withHost(host: String) = newBuilder().scheme("https").host(host).build()

private fun HttpUrl.ikigaiProxy(image: HttpUrl) = newBuilder()
    .encodedPath("/api/img/ikigai.webp")
    .addQueryParameter("url", image.toString())
    .build()
    .toString()

private val IMG3_HOSTS = setOf("image3", "img", "media")
