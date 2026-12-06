plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 41

    deeplink {
        path("/manga/..*")
        path("/chapter/..*")
    }
}
