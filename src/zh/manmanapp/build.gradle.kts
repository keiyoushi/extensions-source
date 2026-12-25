import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "ManmanApp"
    versionCode = 0
    contentWarning = ContentWarning.SAFE

    source {
        name = "漫漫漫画"
        lang = "zh"
        baseUrl = "https://www.manmanapp.com"
    }

    deeplink {
        host("manmanapp.com")
        host("www.manmanapp.com")
        host("m.manmanapp.com")
        host("tmanga.com")
        host("www.tmanga.com")
        host("m.tmanga.com")
        path("/comic-..*")
        path("/comic/detail-..*")
        path("/share/works-..*")
        path("/share/comic-..*")
    }
}
