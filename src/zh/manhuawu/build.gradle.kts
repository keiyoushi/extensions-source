import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Manhuawu"
    versionCode = 0
    contentWarning = ContentWarning.SAFE
    theme = "mccms"

    source {
        name = "漫画屋"
        lang = "zh"
        baseUrl = "https://www.mhua5.com"
    }

    deeplink {
        path("/comic/..*")
        path("/chapter/..*")
        path("/index.php/comic/..*")
        path("/index.php/chapter/..*")
    }
}
