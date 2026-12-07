plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 11

    deeplink {
        path("/seri/..*")
        path("/manga/..*")
    }
}
