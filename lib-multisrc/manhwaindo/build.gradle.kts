plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1

    deeplink {
        path("/series/..*")
        path("/..*-chapter-..*")
    }
}
