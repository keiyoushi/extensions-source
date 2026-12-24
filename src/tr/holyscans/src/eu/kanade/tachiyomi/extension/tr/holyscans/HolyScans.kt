package eu.kanade.tachiyomi.extension.tr.holyscans

import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.multisrc.holytema.HolyTema
import eu.kanade.tachiyomi.source.ConfigurableSource
import keiyoushi.annotation.Source
import keiyoushi.utils.getPreferencesLazy
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

@Source
abstract class HolyScans :
    HolyTema(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val loginMutex = ReentrantLock()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::loginInterceptor)

    private fun loginInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()

        if (request.url.pathSegments.lastOrNull() == "giris") {
            return chain.proceed(request)
        }

        val username = preferences.getString(PREF_USERNAME, "") ?: ""
        val password = preferences.getString(PREF_PASSWORD, "") ?: ""

        if (username.isNotBlank() && password.isNotBlank()) {
            val cookies = network.client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
            val isLoggedIn = cookies.any { it.name.startsWith("wordpress_logged_in_") }

            if (!isLoggedIn) {
                loginMutex.withLock {
                    val cookiesInside = network.client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
                    val isLoggedInInside = cookiesInside.any { it.name.startsWith("wordpress_logged_in_") }

                    if (!isLoggedInInside) {
                        val form = FormBody.Builder()
                            .add("log", username)
                            .add("pwd", password)
                            .add("submit_custom_login", "")
                            .add("rememberme", "forever")
                            .build()

                        val loginRequest = Request.Builder()
                            .url("$baseUrl/giris/")
                            .headers(headers.newBuilder().set("Origin", baseUrl).build())
                            .post(form)
                            .build()
                        chain.proceed(loginRequest).close()
                    }
                }
            }
        }

        return chain.proceed(request)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val usernamePref = EditTextPreference(screen.context).apply {
            key = PREF_USERNAME
            title = "Kullanıcı Adı / E-posta"
            summary = "Gizli kapakları ve bölümleri görebilmek için gereklidir. Hesabınız yoksa site üzerinden oluşturabilirsiniz."
        }
        val passwordPref = EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "Şifre"
            summary = "Hesabınızın şifresi."
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }
        screen.addPreference(usernamePref)
        screen.addPreference(passwordPref)
    }

    companion object {
        private const val PREF_USERNAME = "pref_username"
        private const val PREF_PASSWORD = "pref_password"
    }
}
