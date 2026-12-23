plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 3

    deeplink {
        path("/manga/..*")
        path("/series/..*")
    }
}
