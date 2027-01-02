package com.shashwat.stopify.ui.player

import kotlinx.coroutines.coroutineScope
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.shashwat.stopify.data.SpotifyTrack
import com.shashwat.stopify.data.SpotifyWebClient
import com.shashwat.stopify.data.YtMatcher
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// Semua kemungkinan letak link: alamat tautan, teks jawaban, lalu isi HTML (termasuk kartu dan thumbnail).
// Judul tautan ikut dibawa, untuk dicari di YouTube kalau alamatnya sama sekali tidak ada.
private const val READ_PAGE = """(function(){
var anchors=Array.prototype.slice.call(document.querySelectorAll('a,[role=link]'));
var text=document.body?document.body.innerText:'';
function plain(s){s=s.replace(/\\u003d/gi,'=').replace(/\\u0026/gi,'&').replace(/\\\//g,'/').replace(/&amp;/g,'&');
for(var i=0;i<2;i++)s=s.replace(/%25/g,'%').replace(/%3A/gi,':').replace(/%2F/gi,'/').replace(/%3F/gi,'?').replace(/%3D/gi,'=').replace(/%26/g,'&');
return s}
var ids=[],re=/(?:youtube(?:-nocookie)?\.com\/(?:watch\?(?:[^\s"'<>]*?&)?v=|shorts\/|embed\/|live\/)|youtu\.be\/|ytimg\.com\/vi(?:_webp)?\/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])/g;
[anchors.map(function(a){return a.href||''}).join('\n'),text,document.body?document.body.innerHTML:''].forEach(function(part){
var s=plain(part),m;re.lastIndex=0;while(m=re.exec(s))if(ids.indexOf(m[1])<0)ids.push(m[1])});
var titles=anchors.map(function(a){return (a.innerText||a.getAttribute('aria-label')||'').replace(/\s+/g,' ').trim()})
.filter(function(t){return t.length>7&&t.length<150});
var cap=Array.prototype.some.call(document.querySelectorAll('iframe[src*="recaptcha"]'),function(f){
var r=f.getBoundingClientRect();
return f.src.indexOf('size=invisible')<0&&r.width>200&&r.height>60&&getComputedStyle(f).visibility!='hidden'});
var robot=!document.querySelector('textarea,[data-subtree=aimc]')&&!!document.body&&
/unusual traffic|lalu lintas yang tidak biasa|not a robot|bukan robot/i.test(document.body.innerText);
var check=cap||robot||location.pathname.indexOf('/sorry')==0||location.hostname.indexOf('consent.')==0||
/just a moment/i.test(document.title)||!!document.querySelector('#captcha-form,iframe[src*="challenges.cloudflare.com"]');
var box=document.querySelectorAll('[data-subtree=aimc] a[href]');
var from=document.querySelector('[data-subtree=aimc]')?Array.prototype.map.call(box,function(a){return a.href}).join('\n')
:text+'\n'+anchors.map(function(a){return a.href||''}).join('\n');
var links=[],s=plain(from),m;re.lastIndex=0;while(m=re.exec(s))if(links.indexOf(m[1])<0)links.push(m[1]);
if(!links.length){s=plain(Array.prototype.map.call(document.querySelectorAll('[data-subtree=aimc]'),function(e){return e.innerHTML}).join(' '));
re.lastIndex=0;while(m=re.exec(s))if(links.indexOf(m[1])<0)links.push(m[1]);}
var done=Array.prototype.some.call(document.querySelectorAll('button[aria-label],[role=button][aria-label]'),
function(b){return /^(copy text|salin teks)$/i.test(b.getAttribute('aria-label'))});
var raw=[];s=plain(window.__ai||'');re.lastIndex=0;while(m=re.exec(s))if(raw.indexOf(m[1])<0)raw.push(m[1]);
var boxes=document.querySelectorAll('[data-subtree=aimc]'),last=boxes[boxes.length-1];
var answer=last?last.innerText.replace(/\s+/g,' ').trim().slice(0,90):'';
return JSON.stringify({raw:raw,answer:answer,done:done,check:check,text:text,ids:ids,links:links,titles:titles})})()"""

private const val CATCH_ANSWER = """(function(){var f=window.fetch;if(!f)return;
window.fetch=function(){var a=arguments[0],u=String(a&&a.url||a),p=f.apply(this,arguments);
if(u.indexOf('/async/folif')>=0){window.__ai='';p.then(function(r){return r.clone().text()}).then(function(t){window.__ai=t}).catch(function(){})}
return p}})()"""

private fun JSONObject?.strings(key: String): List<String> =
    this?.optJSONArray(key)?.let { list -> List(list.length()) { list.optString(it) } }.orEmpty()

private suspend fun WebView.read(): JSONObject? = suspendCancellableCoroutine { next ->
    evaluateJavascript(READ_PAGE) { raw ->
        next.resume(runCatching { JSONObject(JSONArray("[$raw]").getString(0)) }.getOrNull())
    }
}

/** Cover lagu dikecilkan jadi JPEG base64 untuk dilampirkan; null kalau tidak terbaca. */
private suspend fun coverBase64(context: Context, url: String?): String? = withContext(Dispatchers.IO) {
    if (url.isNullOrBlank()) return@withContext null
    runCatching {
        val bytes = when {
            url.startsWith("http") -> {
                val conn = java.net.URL(url).openConnection()
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.getInputStream().use { it.readBytes() }
            }
            url.startsWith("/") -> java.io.File(url).readBytes()
            else -> context.contentResolver.openInputStream(Uri.parse(url))!!.use { it.readBytes() }
        }
        val image = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)!!
        val scale = minOf(1f, 640f / maxOf(image.width, image.height))
        val small = android.graphics.Bitmap.createScaledBitmap(
            image, (image.width * scale).toInt(), (image.height * scale).toInt(), true
        )
        val out = java.io.ByteArrayOutputStream()
        small.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
        android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
    }.getOrNull()
}

private suspend fun WebView.js(code: String): String = suspendCancellableCoroutine { next ->
    evaluateJavascript(code) { next.resume(it.orEmpty().trim('"')) }
}

private const val BOX = "var box=Array.prototype.filter.call(document.querySelectorAll('textarea')," +
    "function(t){return t.getClientRects().length>0}).pop();"

/** Melampirkan cover: lewat input file halaman, atau kalau belum ada, lewat "tempel" di kotak tanya. */
private fun attachScript(base64: String) = """(function(){$BOX if(!box)return 'wait';
var raw=atob('$base64'),data=new Uint8Array(raw.length);for(var i=0;i<raw.length;i++)data[i]=raw.charCodeAt(i);
var files=new DataTransfer();files.items.add(new File([data],'cover.jpg',{type:'image/jpeg'}));
var input=Array.prototype.filter.call(document.querySelectorAll('input[type=file]'),
function(f){return !f.accept||f.accept.indexOf('image')>=0})[0];
if(input){input.files=files.files;input.dispatchEvent(new Event('change',{bubbles:true}))}
else{box.focus();box.dispatchEvent(new ClipboardEvent('paste',{clipboardData:files,bubbles:true,cancelable:true}))}
return 'ok'})()"""

private const val COUNT_IMAGES =
    "document.querySelectorAll('img[src^=\"blob:\"],img[src^=\"data:\"]').length"

/** Unggahan cover yang sudah dijawab server Google. */
private const val COUNT_UPLOADS =
    "performance.getEntriesByType('resource').filter(function(e){return e.name.indexOf('/crupload')>0}).length"

private fun typeScript(prompt: String) = """(function(){$BOX if(!box)return 'wait';
box.focus();
Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value').set.call(box,${JSONObject.quote(prompt)});
box.dispatchEvent(new Event('input',{bubbles:true}));return 'ok'})()"""

private const val SEND = """(function(){$BOX if(!box||!box.value)return 'sent';
var send=Array.prototype.filter.call(document.querySelectorAll('button,[role=button]'),function(b){
var label=(b.getAttribute('aria-label')||'').trim();
return /^(send|kirim|submit)/i.test(label)&&!/feedback|masukan/i.test(label)&&b.getClientRects().length>0&&!b.disabled}).pop();
if(send)send.click();
else box.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true}));
return 'tried'})()"""

/** Menunggu kotak tanya, mengisinya, lalu menekan kirim. */
private suspend fun typeAndSend(web: WebView, prompt: String, gap: Long = 1200): Boolean {
    var tries = 0
    while (web.js(typeScript(prompt)) != "ok") {
        if (++tries > 10) return false
        delay(1000)
    }
    repeat(16) {
        delay(if (it == 0) 200L else gap)
        if (web.js(SEND) == "sent") return true
    }
    return false
}

/** Lebih dari separuh kata judul lagu ada di [title]. */
private fun titleHas(title: String, song: String): Boolean {
    val words = YtMatcher.normalize(song.substringBefore(" (").substringBefore(" - "))
        .split(" ").filter { it.isNotBlank() }
    val all = " " + YtMatcher.normalize(title) + " "
    return words.isNotEmpty() && words.count { all.contains(" $it ") } * 2 > words.size
}

private const val AI_URL = "https://www.google.com/search?udm=50"

/** Halaman cadangan dianggap basi setelah ini, lalu diganti yang baru. */
private const val SPARE_MAX_AGE = 5 * 60_000L

/** Jendela AI Mode melayang, untuk memeriksa. Diatur di Pengaturan > Dev; bawaan mati. */
internal object AiWindow {
    private fun prefs(context: Context) = context.getSharedPreferences("dev", Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("ai_window", false)
    fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean("ai_window", on).apply()
}

/** Setiap pencarian memakai "tab" AI Mode baru, yang ditutup begitu selesai. */
@SuppressLint("SetJavaScriptEnabled")
private object AiWeb {
    // Jendela kecil melayang di atas, untuk memeriksa AI Mode. Hanya di mode video / karaoke.
    private var float: android.widget.LinearLayout? = null
    private var shown: WebView? = null
    private var finished = false // pencarian di jendela sudah selesai; dibiarkan tampil untuk diperiksa
    private var big = false

    /** Halaman pencarian yang sedang jalan dipasang di jendela melayang. */
    fun show(context: Context, view: WebView) {
        if (standbyContext == null || !AiWindow.enabled(context)) return hide(context, view)
        val old = shown
        shown = view
        if (old != null && old !== view) { if (finished) destroy(old) else hide(context, old) }
        finished = false
        hide(context, view)
    }

    private fun attach(activity: Activity, view: WebView) {
        removeFloat()
        (view.parent as? ViewGroup)?.removeView(view)
        view.alpha = 1f
        val metrics = activity.resources.displayMetrics
        val width = (metrics.widthPixels * if (big) 0.7f else 0.34f).toInt()
        val height = (metrics.heightPixels * if (big) 0.8f else 0.46f).toInt()
        fun button(label: String, action: () -> Unit) = android.widget.TextView(activity).apply {
            text = label
            textSize = 13f
            setTextColor(android.graphics.Color.WHITE)
            setPadding(24, 10, 24, 10)
            setOnClickListener { action() }
        }
        val bar = android.widget.LinearLayout(activity).apply {
            setBackgroundColor(0xFF333333.toInt())
            addView(button(if (big) "AI Mode (kecilkan)" else "AI Mode (besarkan)") { big = !big; attach(activity, view) },
                android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("✕") { dismiss(activity) })
        }
        // Halaman dibuat dua kali lebih besar lalu diperkecil, supaya tata letaknya tetap normal.
        val page = android.widget.FrameLayout(activity).apply {
            view.pivotX = 0f
            view.pivotY = 0f
            view.scaleX = 0.5f
            view.scaleY = 0.5f
            addView(view, android.widget.FrameLayout.LayoutParams(width * 2, height * 2))
        }
        val box = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(bar, android.widget.LinearLayout.LayoutParams(-1, -2))
            addView(page, android.widget.LinearLayout.LayoutParams(width, height))
        }
        float = box
        activity.findViewById<ViewGroup>(android.R.id.content).addView(
            box, android.widget.FrameLayout.LayoutParams(width, -2, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL)
        )
    }

    private fun removeFloat() {
        val box = float ?: return
        float = null
        shown?.let { (it.parent as? ViewGroup)?.removeView(it) }
        (box.parent as? ViewGroup)?.removeView(box)
    }

    /** Tombol ✕: pencarian yang masih jalan tetap berjalan tersembunyi. */
    private fun dismiss(context: Context) {
        val view = shown ?: return
        removeFloat()
        shown = null
        if (finished) destroy(view) else hide(context, view)
    }

    fun hide(context: Context, view: WebView) {
        if (view.tag == "closed") return
        view.scaleX = 1f
        view.scaleY = 1f
        if (view === shown && context is Activity) return attach(context, view)
        (view.parent as? ViewGroup)?.removeView(view)
        view.alpha = 0.01f
        // Paling bawah: tertutup tampilan aplikasi, tapi halamannya tetap berjalan.
        (context as? Activity)?.findViewById<ViewGroup>(android.R.id.content)
            ?.addView(view, 0, ViewGroup.LayoutParams(-1, -1))
    }

    fun open(context: Context): WebView = WebView(context).apply {
        com.shashwat.stopify.data.WifiGate.guard(this)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        webViewClient = WebViewClient()
        webChromeClient = WebChromeClient()
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.DOCUMENT_START_SCRIPT)) {
            androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                this, CATCH_ANSWER, setOf("https://www.google.com", "https://www.google.co.id")
            )
        }
    }

    // Mode video / karaoke: satu halaman AI Mode kosong sudah dimuat sebelum dibutuhkan.
    private var standbyContext: Context? = null
    private var warm: Context? = null // aplikasi tampil di layar: cadangan disiapkan dari awal
    private var spare: WebView? = null
    private var spareAt = 0L
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val refill = Runnable { prepare() }
    private val expire = Runnable {
        spare?.let { close(it) }
        spare = null
        prepare()
    }

    fun start(context: Context) {
        standbyContext = context
        main.post(refill)
    }

    fun stop() {
        standbyContext = null
        main.removeCallbacks(refill)
        if (warm == null) {
            main.removeCallbacks(expire)
            spare?.let { close(it) }
            spare = null
        }
        shown?.let { view ->
            removeFloat()
            shown = null
            if (finished) destroy(view)
        }
    }

    fun warmUp(context: Context) {
        warm = context
        val old = spare
        if (old == null) prepare()
        else {
            val left = SPARE_MAX_AGE - (android.os.SystemClock.elapsedRealtime() - spareAt)
            main.removeCallbacks(expire)
            main.postDelayed(expire, left.coerceAtLeast(0L))
        }
    }

    /** Aplikasi tidak tampil: halamannya tetap di memori, tapi tidak disegarkan terus. */
    fun cool() {
        warm = null
        if (standbyContext == null) {
            main.removeCallbacks(refill)
            main.removeCallbacks(expire)
        }
    }

    fun release(context: Context) {
        if (warm === context) warm = null
        spare?.takeIf { it.context === context }?.let {
            main.removeCallbacks(expire)
            close(it)
            spare = null
        }
    }

    private fun prepare() {
        val context = standbyContext ?: warm ?: return
        if (spare != null || !com.shashwat.stopify.data.WifiGate.allowed) return
        val view = open(context)
        spare = view
        spareAt = android.os.SystemClock.elapsedRealtime()
        hide(context, view)
        view.loadUrl(AI_URL)
        main.removeCallbacks(expire)
        main.postDelayed(expire, SPARE_MAX_AGE)
    }

    /** Halaman untuk satu pencarian: cadangan yang sudah siap, atau yang baru. Cadangan lalu diisi lagi. */
    fun take(context: Context): WebView {
        val ready = spare?.takeIf { android.os.SystemClock.elapsedRealtime() - spareAt < SPARE_MAX_AGE }
        if (ready == null) spare?.let { close(it) }
        spare = null
        main.removeCallbacks(expire)
        if (standbyContext != null || warm != null) {
            main.removeCallbacks(refill)
            main.postDelayed(refill, 2000L) // tidak berebut dengan pencarian yang sedang jalan
        }
        return ready ?: open(context).apply { loadUrl(AI_URL) }
    }

    fun close(view: WebView) {
        // Yang sedang tampil di jendela dibiarkan dulu; dibuang saat pencarian berikutnya.
        if (view === shown && standbyContext != null) { finished = true; return }
        if (view === shown) { removeFloat(); shown = null }
        destroy(view)
    }

    private fun destroy(view: WebView) {
        view.tag = "closed"
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }
}

/** Dipanggil saat mode video (termasuk karaoke) dibuka dan ditutup. */
internal fun startAiStandby(context: Context) = AiWeb.start(context)
internal fun stopAiStandby() = AiWeb.stop()

/** Dipanggil MainActivity: halaman AI Mode disiapkan selagi aplikasi tampil. */
internal fun warmAi(context: Context) = AiWeb.warmUp(context)
internal fun coolAi() = AiWeb.cool()
internal fun releaseAi(context: Context) = AiWeb.release(context)

/** Menunggu kotak tanya muncul. Kalau tidak muncul juga (mis. gagal dimuat), halamannya dimuat ulang. */
private suspend fun WebView.awaitBox() {
    repeat(25) {
        if (js("(function(){$BOX return box?'ok':'wait'})()") == "ok") return
        if (read()?.optBoolean("check") == true) return // captcha: ditangani pencariannya
        delay(200)
    }
    loadUrl(AI_URL)
    delay(2500)
}

private suspend fun attachImage(web: WebView, base64: String) {
    val uploads = web.js(COUNT_UPLOADS).toIntOrNull() ?: 0
    val before = web.js(COUNT_IMAGES).toIntOrNull() ?: 0
    web.js(attachScript(base64))
    for (i in 1..40) {
        delay(150)
        if ((web.js(COUNT_IMAGES).toIntOrNull() ?: 0) > before) break
    }
    for (i in 1..40) {
        if ((web.js(COUNT_UPLOADS).toIntOrNull() ?: 0) > uploads) break
        delay(100)
    }
    delay(300)
}

/** Cadangan pindah ke Spotify: tanya AI Mode judul dan artis asli. Null = gagal atau captcha. */
internal suspend fun askAiSong(
    context: Context, prompt: String, imageUrl: String?
): com.shashwat.stopify.data.AiMatchRules.Answer? = coroutineScope {
    // Gambar diambil sambil menunggu halaman siap, supaya tidak menambah waktu.
    val image = async { coverBase64(context, imageUrl) }
    val web = AiWeb.take(context)
    try {
        AiWeb.hide(context, web)
        web.awaitBox()
        // Gambar gagal dilampirkan: tetap ditanya dengan teks saja.
        image.await()?.let { attachImage(web, it) }
        if (!typeAndSend(web, prompt, 500)) return@coroutineScope null
        var last: com.shashwat.stopify.data.AiMatchRules.Answer? = null
        var still = 0
        repeat(40) {
            delay(700)
            val page = web.read()
            if (page?.optBoolean("check") == true) return@coroutineScope null
            val now = com.shashwat.stopify.data.AiMatchRules.parse(page?.optString("text").orEmpty())
            still = if (now != null && now == last) still + 1 else 0
            last = now
            if (still >= 2) return@coroutineScope now
        }
        last
    } finally {
        AiWeb.close(web)
    }
}

/** Menampilkan WebView AI Mode yang biasanya tersembunyi. */
@Composable
private fun AiPeek(context: Context, web: WebView, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            AndroidView(modifier = Modifier.fillMaxSize(), factory = {
                (web.parent as? ViewGroup)?.removeView(web)
                web.alpha = 1f
                web
            })
            DisposableEffect(web) { onDispose { AiWeb.hide(context, web) } }
        }
    }
}

/** Judul dan kanal video; null kalau jaringannya gagal, pasangan kosong kalau videonya tidak ada. */
private suspend fun videoInfo(videoId: String): Pair<String, String>? = withContext(Dispatchers.IO) {
    try {
        val url = "https://www.youtube.com/oembed?format=json&url=" +
            Uri.encode("https://www.youtube.com/watch?v=$videoId")
        val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", SpotifyWebClient.USER_AGENT)
        if (conn.responseCode !in 200..299) return@withContext "" to ""
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        json.optString("title") to json.optString("author_name")
    } catch (e: java.io.IOException) {
        null
    } catch (e: org.json.JSONException) {
        "" to ""
    }
}

/**
 * Lagu pemilik video ini. Jawaban AI tidak diminta berformat, jadi urutannya tidak dipercaya:
 * dicocokkan dari judul videonya. Yang artisnya juga cocok didahulukan.
 */
private fun ownerOf(title: String, channel: String, songs: List<SpotifyTrack>): SpotifyTrack? {
    val same = songs.filter { titleHas(title, it.name) }
    val who = " " + YtMatcher.normalize("$title $channel").replace(" ", "") + " "
    val byArtist = same.filter {
        val artist = YtMatcher.normalize(it.artist.substringBefore(",")).replace(" ", "")
        artist.isNotEmpty() && who.contains(artist)
    }
    // Judul satu kata terlalu umum: tanpa artis yang cocok tidak dipakai.
    return byArtist.maxByOrNull { it.name.length }
        ?: same.singleOrNull()?.takeIf { YtMatcher.normalize(it.name).contains(' ') }
}

private fun clipPrompt(name: String) = listOf(
    "INPUT_RAW_FILENAME = \"$name\"",
    "INPUT_COVER_IMAGE = [ATTACHED_IMAGE]",
    "MAX_LINKS = 5",
    "",
    "ROLE: Automated YouTube Official Music Video & Visual Matcher",
    "EXECUTION_PIPELINE:",
    "1. PARSE_METADATA & VISUALS:",
    "   - Strip extensions (.mp3, .wav, .m4a, .flac), track numbers, bitrates (320kbps, 128k), URLs, and bracketed noise ([Official], (Live), etc.).",
    "   - Fix obvious typos. Isolate <ARTIST> and <SONG_TITLE>.",
    "   - Extract visual cues from INPUT_COVER_IMAGE (artist outfit, background scenery, color palette, text overlays, channel watermark/logo).",
    "2. SEARCH:",
    "   - Execute targeted YouTube searches using: \"<ARTIST>\" \"<SONG_TITLE>\" official music video, plus any detected visual text or label names.",
    "3. FILTER (ALL REQUIRED):",
    "   - Video title must contain core keywords of <SONG_TITLE>.",
    "   - Performance must feature <ARTIST> (or match the exact release/collaboration shown in INPUT_COVER_IMAGE).",
    "   - Exclude: karaoke, instrumental, minus one, tanpa vokal, reaction, tutorial, sped up, slowed.",
    "4. RANKING & BACKUP FILL (PRIORITIZE ACTUAL VIDEO CLIPS):",
    "   - Strictly sort results by Priority order (Priority 1 -> Priority 2 -> Priority 3 -> Priority 4).",
    "   - Always rank videos with real moving footage (video clips / live performance videos) above static-image audio or lyric videos.",
    "   - Priority 1 (Top Focus - Exact Video Clip Match): Official music video (with real video clip) whose thumbnail or video frames visually match INPUT_COVER_IMAGE, plus exact <ARTIST> and <SONG_TITLE>.",
    "   - Priority 2 (Primary Video Clips): Official music video or live performance video clip from the primary label/artist channel featuring <ARTIST> and <SONG_TITLE>.",
    "   - Priority 3 (Other Video Clips): Verified re-uploads or alternative live/music video clips matching <ARTIST> and <SONG_TITLE>.",
    "   - Priority 4 (Static Backups - Fill Only If Needed): Official lyric video, static-cover official audio, or closest audio uploads ONLY to fill remaining slots if Priorities 1–3 return fewer than MAX_LINKS.",
    "5. OUTPUT_STRICT:",
    "   - Return best matches first, up to MAX_LINKS results.",
    "   - Output ONLY raw, clickable URLs, one per line.",
    "   - NO video titles, NO Markdown links, NO code blocks, NO bullet points, NO numbering, NO extra text, NO video cards.",
    "   - Only use verified YouTube video IDs directly from search results."
).joinToString("\n")

/** Lampirkan cover lagunya (wajib), tulis prompt-nya, kirim. */
private suspend fun askOne(web: WebView, song: SpotifyTrack, cover: String, fail: (String) -> Unit): Boolean {
    var tries = 0
    while (web.js("(function(){$BOX return box?'ok':'wait'})()") != "ok") {
        if (++tries > 10) { fail("kotak tanya tidak muncul"); return false }
        delay(1000)
    }
    val uploads = web.js(COUNT_UPLOADS).toIntOrNull() ?: 0
    val before = web.js(COUNT_IMAGES).toIntOrNull() ?: 0
    web.js(attachScript(cover))
    var attached = false
    for (i in 1..60) {
        delay(200)
        if ((web.js(COUNT_IMAGES).toIntOrNull() ?: 0) > before) { attached = true; break }
    }
    if (!attached) { fail("cover gagal dilampirkan"); return false }
    // Lanjut begitu unggahannya selesai; paling lama 4 detik.
    for (i in 1..40) {
        if ((web.js(COUNT_UPLOADS).toIntOrNull() ?: 0) > uploads) break
        delay(100)
    }
    delay(300)
    val artist = song.artist.takeUnless { it == "Artis tidak dikenal" || it == "Tanpa artis" }.orEmpty()
    val name = if (artist.isBlank()) song.name else "$artist - ${song.name}"
    val sent = typeAndSend(web, clipPrompt(name), 500)
    if (!sent) fail("tombol kirim tidak jalan")
    return sent
}

/** Menyebut di tahap mana pencarian gagal. */
private fun tellWhy(context: Context, why: String) =
    android.widget.Toast.makeText(context, "AI Mode: $why", android.widget.Toast.LENGTH_LONG).show()

/**
 * Mencari link video SATU lagu lewat AI Mode. [onDone] dipanggil sekali: id videonya,
 * atau null kalau tidak ketemu (pemanggil memakai pencarian YouTube biasa).
 */
@Composable
internal fun AiVideoSeek(
    song: SpotifyTrack,
    peek: Boolean,
    onPeek: (Boolean) -> Unit,
    onDismissPeek: () -> Unit = {},
    onDone: (String?) -> Unit
) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val showPeek by rememberUpdatedState(onPeek)
    val peeking by rememberUpdatedState(peek)
    var attempt by remember(song.id) { mutableStateOf(0) } // gagal sekali: diulang di halaman baru
    val web = remember(context, song.id, attempt) { AiWeb.take(context) }

    DisposableEffect(web) {
        AiWeb.show(context, web)
        onDispose { AiWeb.close(web) }
    }

    LaunchedEffect(web, song.id) {
        // Cover diambil selagi halamannya disiapkan.
        val cover = async { coverBase64(context, song.coverUrl) }
        web.awaitBox()
        val old = mutableSetOf<String>() // link yang sudah ada sebelum bertanya
        var links = emptyList<String>()
        var waited = 0L
        var last = android.os.SystemClock.elapsedRealtime()
        var checking = false
        var sent = false
        var sentText = ""
        var lastText = ""
        var still = 0L
        var raw = emptyList<String>() // dari jawaban mentah, cadangan kalau di halaman tidak terbaca
        var answer = ""
        var why = "halaman tidak siap"
        while (waited < if (sent) 45_000L else 20_000L) {
            delay(300L)
            val now = android.os.SystemClock.elapsedRealtime()
            val step = now - last
            if (!peeking && !checking) waited += step
            last = now
            val page = web.read()
            val check = page?.optBoolean("check") == true
            if (check && !checking) showPeek(true)
            if (!check && checking) showPeek(false)
            checking = check
            if (check || page == null) continue
            if (!sent) {
                old += page.strings("links")
                val image = cover.await() ?: run { why = "cover lagu tidak terbaca"; null } ?: break
                if (!askOne(web, song, image) { why = it }) break
                sent = true
                sentText = web.read()?.optString("text").orEmpty()
                lastText = sentText
                waited = 0L
                last = android.os.SystemClock.elapsedRealtime()
                continue
            }
            links = page.strings("links").filter { it !in old }
            raw = page.strings("raw").filter { it !in old }
            answer = page.optString("answer")
            if (links.size >= 5) break
            val text = page.optString("text")
            still = if (text == lastText) still + step else 0L
            lastText = text
            val done = page.optBoolean("done")
            val patience = if (links.isEmpty()) { if (done) 4_000L else 20_000L } else { if (done) 600L else 2_000L }
            if (text != sentText && still >= patience) break
        }
        showPeek(false)
        cover.cancel()
        links = links.ifEmpty { raw }.take(5)
        // Diulang hanya kalau gagalnya cepat, supaya tidak menunggu dua kali.
        if (links.isEmpty() && attempt == 0 && (!sent || waited < 15_000L)) {
            attempt = 1
            return@LaunchedEffect
        }
        if (links.isEmpty()) tellWhy(
            context, if (!sent) why else if (answer.isBlank()) "terkirim, tapi tidak ada jawaban" else "jawaban tanpa link: $answer"
        )
        if (links.isNotEmpty()) com.shashwat.stopify.data.VideoPick.setAi(context, song, links)
        done(links.firstOrNull()) // link teratas langsung dipakai
    }

    if (peek) AiPeek(context, web) { onPeek(false); onDismissPeek() }
}

private fun karaokePrompt(name: String, max: Int) = listOf(
    "INPUT_RAW_FILENAME = \"[$name]\"",
    "MAX_LINKS = $max",
    "",
    "ROLE: Automated YouTube Karaoke Search & Metadata Parser",
    "EXECUTION_PIPELINE:",
    "1. PARSE_METADATA:",
    "   - Strip extensions (.mp3, .wav, .m4a, .flac), track numbers, bitrates (320kbps, 128k), URLs, and bracketed noise ([Official], (Audio), etc.).",
    "   - Isolate <ARTIST> and <SONG_TITLE>.",
    "2. SEARCH:",
    "   - Search YouTube for: \"<ARTIST>\" \"<SONG_TITLE>\" karaoke.",
    "3. FILTER (ALL REQUIRED):",
    "   - Title contains core keywords of <SONG_TITLE>.",
    "   - Title contains at least one: [karaoke | instrumental | minus one | tanpa vokal | no vocal].",
    "   - Must match <ARTIST>'s exact song.",
    "4. RANKING:",
    "   - Priority 1: Karaoke with original official music video.",
    "   - Priority 2: Scrolling lyrics karaoke.",
    "   - backup only: Live, acoustic, cover, or instrumental.",
    "   - Tie-breaker: Title contains \"<ARTIST> <SONG_TITLE>\", ",
    "5. OUTPUT_STRICT:",
    "   - Return up to MAX_LINKS results (fewer if less match).",
    "   - Output ONLY the raw, clickable URLs, one per line: link",
    "   - DO NOT use Markdown link syntax [Title](URL) and DO NOT display video titles.",
    "   - NO code blocks, NO bullet points, NO numbering, NO extra text, NO video cards.",
    "   - Only use verified video IDs from search results.."
).joinToString("\n")

/**
 * Mencari video karaoke lewat halaman AI Mode baru. Captcha ditampilkan supaya diklik sendiri;
 * kalau ditutup, [onDone] dapat daftar kosong. Jumlah hasil diatur di Pengaturan, tidak disimpan.
 */
@Composable
internal fun AiKaraokeSeek(song: SpotifyTrack, onDone: (List<KaraokeClip>) -> Unit) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    var peek by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) } // gagal sekali: diulang di halaman baru
    val web = remember(attempt) { AiWeb.take(context) }

    DisposableEffect(web) {
        AiWeb.show(context, web)
        onDispose { AiWeb.close(web) }
    }

    LaunchedEffect(web) {
        val max = KaraokeCount.get(context)
        web.awaitBox()
        val old = mutableSetOf<String>() // link yang sudah ada sebelum bertanya
        var links = emptyList<String>()
        var waited = 0
        var sent = false
        var sentText = ""
        var lastText = ""
        var still = 0
        var raw = emptyList<String>()
        var answer = ""
        var why = "halaman tidak siap"
        val artist = song.artist.takeUnless { it == "Artis tidak dikenal" || it == "Tanpa artis" }.orEmpty()
        val name = "$artist ${song.name}".trim() // seadanya, dirapikan oleh AI

        while (waited < if (sent) 150 else 20) {
            delay(300L)
            val page = web.read()
            // Captcha: ditampilkan, waktunya tidak dihitung.
            peek = page?.optBoolean("check") == true
            if (peek) continue
            waited++
            if (page == null) continue
            if (!sent) {
                old += page.strings("links")
                var tries = 0
                while (web.js("(function(){$BOX return box?'ok':'wait'})()") != "ok" && tries < 10) { tries++; delay(1000) }
                if (!typeAndSend(web, karaokePrompt(name, max), 500)) { why = "tombol kirim tidak jalan"; break }
                sent = true
                sentText = web.read()?.optString("text").orEmpty()
                lastText = sentText
                waited = 0
                continue
            }
            links = page.strings("links").filter { it !in old }
            raw = page.strings("raw").filter { it !in old }
            answer = page.optString("answer")
            if (links.size >= max) break // sudah cukup: tidak menunggu apa pun lagi
            val text = page.optString("text")
            still = if (text == lastText) still + 1 else 0
            lastText = text
            // AI memberi kurang dari yang diminta: selesai setelah jawabannya diam.
            val ready = page.optBoolean("done")
            val patience = if (links.isEmpty()) { if (ready) 13 else 67 } else { if (ready) 2 else 7 }
            if (text != sentText && still >= patience) break
        }
        peek = false
        if (links.isEmpty() && attempt == 0 && (!sent || waited < 50)) {
            attempt = 1
            return@LaunchedEffect
        }
        links = links.ifEmpty { raw }
        if (links.isEmpty()) tellWhy(
            context, if (!sent) why else if (answer.isBlank()) "terkirim, tapi tidak ada jawaban" else "jawaban tanpa link: $answer"
        )
        done(links.take(max).map { KaraokeClip(it) }) // urutan dan isinya persis dari AI
    }

    if (peek) AiPeek(context, web) { peek = false; done(emptyList()) }
}

/**
 * Merapikan nama lagu lewat AI Mode tanpa tombol: kirim, tunggu jawaban, masukkan ke database,
 * lanjut putaran berikutnya. Halamannya hanya ditampilkan kalau ada captcha.
 */
@Composable
internal fun AiRename(onDone: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val done by rememberUpdatedState(onDone)
    var round by remember { mutableStateOf(0) }
    var peek by remember { mutableStateOf(false) }
    val web = remember(round) { AiWeb.open(context) }

    DisposableEffect(web) {
        AiWeb.hide(context, web)
        onDispose { AiWeb.close(web) }
    }

    LaunchedEffect(web) {
        val songs = withContext(Dispatchers.IO) { com.shashwat.stopify.data.SongDb.unnamed(app).take(25) }
        if (songs.isEmpty()) { done(); return@LaunchedEffect }
        val lines = songs.map { (sha, e) ->
            val file = e.optString("file")
            val (words, id) = com.shashwat.stopify.data.SongDb.cleanFileName(file)
            // Nama file yang hanya berisi id: judulnya diambil dulu dari YouTube.
            val name = words.ifBlank {
                val info = id?.let { videoInfo(it) }
                if (info != null && info.first.isNotBlank()) "${info.first} (kanal: ${info.second})" else file
            }
            "${sha.take(10)} = ${name.replace('|', ' ').replace('\n', ' ')}"
        }
        val prompt = "Rapikan nama lagu berikut menjadi nama artis dan judul asli. Balas HANYA di dalam satu blok kode, " +
            "satu lagu per baris, format KODE|Artis|Judul. Kode jangan diubah. Semua kode harus dijawab; kalau artisnya tidak diketahui, tulis Tanpa artis.\n" +
            lines.joinToString("\n")

        web.loadUrl("https://www.google.com/search?udm=50")
        delay(2500)
        var waited = 0
        while (true) {
            delay(1000)
            // Captcha: ditampilkan, waktunya tidak dihitung.
            peek = web.read()?.optBoolean("check") == true
            if (peek) continue
            if (web.js("(function(){$BOX return box?'ok':'wait'})()") == "ok") break
            if (++waited > 20) { done(); return@LaunchedEffect }
        }
        if (!typeAndSend(web, prompt)) { done(); return@LaunchedEffect }
        val sentText = web.read()?.optString("text").orEmpty()
        var text = sentText
        var still = 0
        waited = 0
        while (waited < 90 && !(text != sentText && still >= 6)) {
            delay(1000)
            val page = web.read()
            peek = page?.optBoolean("check") == true
            if (peek) continue
            waited++
            val now = page?.optString("text") ?: continue
            still = if (now == text) still + 1 else 0
            text = now
        }
        val count = withContext(Dispatchers.IO) {
            com.shashwat.stopify.data.SongDb.apply(app, text).also { count ->
                if (count > 0) {
                    val shas = songs.map { it.first }
                    com.shashwat.stopify.data.SongDb.fallback(app, shas)
                    com.shashwat.stopify.data.SongDb.markAsked(app, shas)
                }
            }
        }
        // Tidak ada yang terbaca: berhenti, dicoba lagi lain waktu.
        if (count > 0) {
            com.shashwat.stopify.ui.screens.LibraryScan.named(context)
            round++
        } else done()
    }

    if (peek) AiPeek(context, web) { peek = false; done() }
}
