plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 0

    deeplink {
        path("/manga/..*")
    }
}
