package keiyoushi.network

import okhttp3.HttpUrl
import okhttp3.Protocol
import okhttp3.Request

/**
 * How a browser would make a request: its [kind] and the page it comes [from].
 *
 * Pass one to `get`/`post`, e.g. `client.get(url, Fetch.XHR)` or `client.get(url, Fetch.DOCUMENT.from(mangaUrl))`, or
 * set it on a [Request.Builder] with [fetch]. Takes effect on a `KeiSource`'s client; other clients ignore it.
 *
 * Pick the one named after the filter the site's own request shows under in the browser's DevTools Network tab:
 *
 * | DevTools filter | `Fetch`    | For                                          |
 * |-----------------|------------|----------------------------------------------|
 * | Doc             | [DOCUMENT] | opening a page; submitting a form            |
 * | Fetch/XHR       | [XHR]      | JSON APIs, ajax, GraphQL                     |
 * | JS              | [SCRIPT]   | reading a script, e.g. for an API key        |
 * | Img             | [IMAGE]    | images                                       |
 * | Media           | [MEDIA]    | audio, e.g. a page's background music        |
 * | -               | [NONE]     | only when the request has to go out as built |
 *
 * With a `User-Agent` naming Chrome (or another Chromium browser), Firefox, or Safari/WKWebView, any kind but [NONE]
 * adds the headers that browser sends for it and puts them in its order; fetch metadata and client hints go to secure
 * origins only. Headers the request already has are kept, except core's own `Cache-Control` directives, the charset of
 * a JSON `Content-Type`, and `Priority` where the browser omits it over HTTP/1.1. With
 * any other `User-Agent` (an app's own API client) the request goes out as built, apart from the `Referer` of [from].
 *
 * A GET without a `Fetch` that carries `Cache-Control: no-store` is taken for an app cover and sent with the source's
 * `imageFetch`.
 */
class Fetch private constructor(val kind: Kind, val from: String?) {
    /** Named after the filters of DevTools' Network tab. */
    enum class Kind {
        /** A page load (Doc). */
        DOCUMENT,

        /** The page's own `fetch()`/XHR call, e.g. a JSON API or an ajax endpoint (Fetch/XHR). */
        XHR,

        /** A script load, e.g. a JS bundle read for an API key or a route (JS). */
        SCRIPT,

        /** An image load (Img). */
        IMAGE,

        /**
         * An `<audio>` element's load (Media). Sent with `Accept-Encoding: identity` unless the request sets one, and with
         * browser headers also `Range: bytes=0-`.
         */
        MEDIA,

        /** The request goes out as built, without the headers a browser adds. */
        NONE,
    }

    /**
     * The same kind, coming from [page], e.g. the chapter page for the reader's calls; a path is resolved against
     * `baseUrl`. It goes out as `Referer` the way browsers send it: in full to the same origin, as the origin
     * elsewhere, and not at all from https to http. Replaces the request's own `Referer`, on every redirect hop; with
     * [Kind.NONE] the `Referer` is all it sets.
     */
    fun from(page: String) = Fetch(kind, page)

    /** The same kind, coming from [page], see [from]. */
    fun from(page: HttpUrl) = from(page.toString())

    companion object {
        /** [Kind.DOCUMENT], from no page. */
        val DOCUMENT = Fetch(Kind.DOCUMENT, null)

        /** [Kind.XHR], from no page. */
        val XHR = Fetch(Kind.XHR, null)

        /** [Kind.SCRIPT], from no page. */
        val SCRIPT = Fetch(Kind.SCRIPT, null)

        /** [Kind.IMAGE], from no page. */
        val IMAGE = Fetch(Kind.IMAGE, null)

        /** [Kind.MEDIA], from no page. */
        val MEDIA = Fetch(Kind.MEDIA, null)

        /** [Kind.NONE], from no page. */
        val NONE = Fetch(Kind.NONE, null)
    }
}

/** Sends the request the way [fetch] says a browser would. */
fun Request.Builder.fetch(fetch: Fetch): Request.Builder = kind(fetch.kind).tag(FromPage::class.java, fetch.from?.let(::FromPage))

internal fun Request.Builder.kind(kind: Fetch.Kind): Request.Builder = tag(Fetch.Kind::class.java, kind)

/** The page a request comes from, see [Fetch.from]. */
internal class FromPage(val page: String)

internal val Request.kind: Fetch.Kind? get() = tag(Fetch.Kind::class.java)

/**
 * The protocol a transport that replaces OkHttp's network call speaks, such as lib:cronet's, set as a request tag.
 * Requests on such a transport have no OkHttp connection to read it from. With browser headers, [Protocol.HTTP_2] keeps
 * `Priority`, which Chrome drops over HTTP/1.1, and adds Firefox's `te: trailers`.
 */
class TransportProtocol(val protocol: Protocol)
