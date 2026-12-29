package eu.kanade.tachiyomi.extension.tr.holyscans

import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.multisrc.holytema.AjaxDto
import eu.kanade.tachiyomi.multisrc.holytema.HolyTema
import eu.kanade.tachiyomi.source.ConfigurableSource
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

@Source
abstract class HolyScans :
    HolyTema(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::loginInterceptor)
        .addInterceptor(::pageInterceptor)

    private fun loginInterceptor(chain: Interceptor.Chain): Response {
        val username = preferences.getString(PREF_USERNAME, "")!!
        val password = preferences.getString(PREF_PASSWORD, "")!!
        if (username.isNotBlank() && password.isNotBlank()) chain.login(username, password)
        return chain.proceed(chain.request())
    }

    // Kept so each request doesn't send them again
    private var refusedLogin: Pair<String, String>? = null

    @Synchronized
    private fun Interceptor.Chain.login(username: String, password: String) {
        val login = username to password
        if (isLoggedIn() || login == refusedLogin) return
        val nonceForm = FormBody.Builder().add("action", "holy_refresh_auth_nonce").build()
        val nonce = post("wp-admin/admin-ajax.php", nonceForm, Fetch.XHR).parseAs<AjaxDto<NonceDto>>().data.login
        val form = FormBody.Builder()
            .add("holy_login_nonce", nonce)
            .add("log", username)
            .add("pwd", password)
            .add("rememberme", "forever")
            .add("submit_custom_login", "1")
            .build()
        post("giris/", form, Fetch.DOCUMENT).close()
        if (!isLoggedIn()) refusedLogin = login
    }

    private fun Interceptor.Chain.post(path: String, form: FormBody, fetch: Fetch) = proceed(
        Request.Builder().url("$baseUrl/$path").headers(headers).post(form).fetch(fetch.from("$baseUrl/giris/")).build(),
    )

    private fun isLoggedIn() = network.client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
        .any { it.name.startsWith("wordpress_logged_in_") }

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

    @Serializable
    class NonceDto(val login: String)

    companion object {
        private const val PREF_USERNAME = "pref_username"
        private const val PREF_PASSWORD = "pref_password"
    }
}
