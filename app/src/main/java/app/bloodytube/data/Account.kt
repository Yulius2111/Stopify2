package app.bloodytube.data

import android.webkit.CookieManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Sesi YouTube Music dari WebView login; tanpa login semuanya anonim. */
object Account {
    private const val HOST = "https://music.youtube.com"
    private val all: String get() = CookieManager.getInstance().getCookie(HOST).orEmpty()
    val signedIn: Boolean get() = all.contains("SAPISID=")
    val cookie: String get() = all.takeIf { it.contains("SAPISID=") }.orEmpty()
    /** Hanya SAPISID: cookie lain sering berganti padahal akunnya sama. */
    val key: Int get() = cookie.split(';').map { it.trim() }.firstOrNull { it.startsWith("SAPISID=") }?.hashCode() ?: 0

    private val whoNow = MutableStateFlow(0)
    val who: StateFlow<Int> = whoNow
    fun changed() { whoNow.value = key }
}
