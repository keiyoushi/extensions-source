import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "HentaiTnT"
    pkgName = "en.manhwaxxl"
    versionCode = 2
    contentWarning = ContentWarning.NSFW

    source {
        lang = "en"
        baseUrl = "https://hentaitnt.net"
        id = 1823408414151467671L
    }
}
