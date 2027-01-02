package com.shashwat.stopify.ui.screens

import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.bloodytube.data.Account
import app.bloodytube.engine.Profile
import app.bloodytube.ui.Face
import app.bloodytube.ui.Ink
import app.bloodytube.ui.Type
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest

private const val ORIGIN = "https://music.youtube.com"

/** Nama dan foto akun dari menu akun YouTube Music; null kalau gagal diambil. */
private fun fetchProfile(): Profile? = runCatching {
    val cookie = Account.cookie
    val sapisid = cookie.split(';').map { it.trim() }.first { it.startsWith("SAPISID=") }.substringAfter('=')
    val time = System.currentTimeMillis() / 1000
    val hash = MessageDigest.getInstance("SHA-1").digest("$time $sapisid $ORIGIN".toByteArray())
        .joinToString("") { "%02x".format(it) }
    val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20260101.01.00"}}}"""
    val request = Request.Builder().url("$ORIGIN/youtubei/v1/account/account_menu?prettyPrint=false")
        .header("Cookie", cookie).header("Authorization", "SAPISIDHASH ${time}_$hash")
        .header("Origin", ORIGIN).header("X-Goog-AuthUser", "0")
        .post(body.toRequestBody("application/json".toMediaType())).build()
    OkHttpClient().newCall(request).execute().use { response ->
        val head = JSONObject(response.body!!.string()).getJSONArray("actions").getJSONObject(0)
            .getJSONObject("openPopupAction").getJSONObject("popup").getJSONObject("multiPageMenuRenderer")
            .getJSONObject("header").getJSONObject("activeAccountHeaderRenderer")
        fun text(key: String) = head.optJSONObject(key)?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
        val photos = head.optJSONObject("accountPhoto")?.optJSONArray("thumbnails")
        Profile(text("accountName"), text("channelHandle"), photos?.optJSONObject(photos.length() - 1)?.optString("url").orEmpty())
    }
}.getOrNull()

private var kept: Pair<Int, Profile>? = null

/** Profil akun yang sedang login, diambil sekali per akun. */
internal suspend fun ytmProfile(): Profile? {
    val key = Account.key
    kept?.let { if (it.first == key) return it.second }
    return withContext(Dispatchers.IO) { fetchProfile() }?.also { kept = key to it }
}

/** Keluar hanya dari Google/YouTube; login Spotify tidak ikut terhapus. */
private fun signOut() {
    val jar = CookieManager.getInstance()
    for (url in listOf(ORIGIN, "https://www.youtube.com", "https://accounts.google.com", "https://www.google.com")) {
        val host = url.substringAfter("//")
        val root = "." + host.split('.').takeLast(2).joinToString(".")
        jar.getCookie(url).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.forEach {
            jar.setCookie(url, "$it=; Max-Age=0; Path=/; Secure")
            jar.setCookie(url, "$it=; Max-Age=0; Path=/; Secure; Domain=$root")
        }
    }
    jar.flush()
    Account.changed()
}

/** Sudah login: tampilkan akunnya. Belum login: halaman login Google. */
@Composable
internal fun YtmProfile(onClose: () -> Unit) {
    val signedIn = remember { Account.signedIn }
    if (signedIn) {
        var loading by remember { mutableStateOf(true) }
        val profile by produceState<Profile?>(null) {
            value = ytmProfile()
            loading = false
        }
        // Panel menempel di atas; ketuk di luar panel untuk menutup.
        Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onClose)) {
                Column(
                    Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(8.dp).widthIn(max = 480.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp)).background(Color(0xFF1B1214))
                        .clickable(remember { MutableInteractionSource() }, null) {}.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val name = profile?.name?.ifEmpty { null } ?: "Akun YouTube Music"
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (loading) CircularProgressIndicator(Modifier.size(56.dp).padding(12.dp), Ink.Blood)
                        else Face(profile?.photo.orEmpty(), name, 56.dp)
                        Column {
                            Text(name, style = Type.Title)
                            Text(profile?.handle?.ifEmpty { null } ?: "Sudah login", style = Type.Small)
                        }
                    }
                    TextButton({ signOut(); onClose() }, Modifier.fillMaxWidth()) {
                        Text("Sign out", style = Type.Label, color = Ink.Bright)
                    }
                }
            }
        }
    } else Dialog({ onClose(); Account.changed() }, DialogProperties(usePlatformDefaultWidth = false)) {
        AndroidView(modifier = Modifier.fillMaxSize().background(Color.White), onRelease = { it.destroy() }, factory = {
            WebView(it).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
                webViewClient = object : WebViewClient() {
                    // Login berhasil: tutup sendiri, tidak perlu menampilkan web YT Music.
                    override fun onPageFinished(view: WebView, url: String) {
                        if (url.startsWith(ORIGIN) && Account.signedIn) {
                            CookieManager.getInstance().flush()
                            Account.changed()
                            onClose()
                        }
                    }
                }
                loadUrl("https://accounts.google.com/ServiceLogin?continue=https://music.youtube.com/")
            }
        })
    }
}
