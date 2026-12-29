plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1

    deeplink {
        path("/webtoon/..*")
        path("/tur/..*")
        path("/katalog")
    }
}
