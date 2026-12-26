plugins {
    alias(kei.plugins.multisrc)
}

keiyoushi {
    baseVersionCode = 1

    deeplink {
        path("/mview1.php")
        path("/mview2.php")
    }
}
