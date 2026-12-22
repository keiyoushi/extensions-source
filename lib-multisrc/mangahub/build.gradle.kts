plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 42

    deeplink {
        path("/manga/..*")
        path("/chapter/..*")
    }
}
