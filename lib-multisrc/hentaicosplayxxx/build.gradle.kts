plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1

    deeplink {
        path("/image/..*")
        path("/story/..*")
    }
}
