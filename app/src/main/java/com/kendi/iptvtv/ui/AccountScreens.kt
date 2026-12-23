package com.kendi.iptvtv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import android.widget.Toast
import com.kendi.iptvtv.Graph
import com.kendi.iptvtv.player.play
import com.kendi.iptvtv.data.Account
import com.kendi.iptvtv.data.AccountType
import com.kendi.iptvtv.data.normalizeServer
import com.kendi.iptvtv.data.xtreamFromM3uUrl
import com.kendi.iptvtv.update.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

// =============================== HESAPLAR ===============================
@Composable
fun AccountsScreen(nav: Nav) {
    val store = Graph.store
    val repo = Graph.repo
    var accounts by remember { mutableStateOf(store.accounts()) }
    var busyName by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val firstFocus = rememberInitialFocus()

    fun login(acc: Account) {
        if (busyName != null) return
        busyName = acc.name
        error = null
        scope.launch {
            try {
                repo.login(acc)
                nav.replaceAll(screenAfterLogin())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = "${acc.name}: ${e.friendly()}"
            } finally {
                busyName = null
            }
        }
    }

    LaunchedEffect(Unit) {
        if (!Graph.autoLoginTried) {
            Graph.autoLoginTried = true
            val last = store.lastAccountId
            accounts.firstOrNull { it.id == last }?.let { login(it) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 96.dp, vertical = 48.dp)
        ) {
            Text("Hesaplar", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Bir hesap seçin veya yeni hesap ekleyin", color = Muted)
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = Color(0xFFFF6B6B))
            }
            Spacer(Modifier.height(24.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(6.dp),
            ) {
                itemsIndexed(accounts) { index, acc ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FocusCard(
                            onClick = { login(acc) },
                            modifier = Modifier
                                .weight(1f)
                                .height(76.dp)
                                .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier),
                            focusScale = 1.02f,
                        ) { _ ->
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 20.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(acc.name, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                                Text(
                                    text = if (acc.type == AccountType.XTREAM) "Xtream Codes · ${acc.server}" else "M3U · ${acc.m3uUrl}",
                                    color = Color.White.copy(alpha = 0.7f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        TvButton("Düzenle") { nav.push(Screen.Login(acc)) }
                        Spacer(Modifier.width(12.dp))
                        TvButton("Sil") {
                            store.deleteAccount(acc.id)
                            accounts = store.accounts()
                        }
                    }
                }
                item {
                    FocusCard(
                        onClick = { nav.push(Screen.Login(null)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .then(if (accounts.isEmpty()) Modifier.focusRequester(firstFocus) else Modifier),
                        focusScale = 1.02f,
                    ) { _ ->
                        Text(
                            "+  Yeni hesap ekle",
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(horizontal = 20.dp),
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }

        busyName?.let { name ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(16.dp))
                    Text("$name hesabına bağlanılıyor…")
                }
            }
        }
    }
}

// =============================== GİRİŞ / HESAP EKLE ===============================
@Composable
fun LoginScreen(nav: Nav, edit: Account?) {
    var type by rememberSaveable { mutableStateOf(edit?.type ?: AccountType.XTREAM) }
    var name by rememberSaveable { mutableStateOf(edit?.name ?: "") }
    var server by rememberSaveable { mutableStateOf(edit?.server ?: "") }
    var username by rememberSaveable { mutableStateOf(edit?.username ?: "") }
    var password by rememberSaveable { mutableStateOf(edit?.password ?: "") }
    var m3uUrl by rememberSaveable { mutableStateOf(edit?.m3uUrl ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val firstFocus = rememberInitialFocus()

    fun submit() {
        if (busy) return
        error = null
        val id = edit?.id ?: UUID.randomUUID().toString()
        val acc: Account = when (type) {
            AccountType.XTREAM -> {
                if (server.isBlank() || username.isBlank() || password.isBlank()) {
                    error = "Sunucu adresi, kullanıcı adı ve şifre gerekli."
                    return
                }
                Account(
                    id = id,
                    name = name.trim().ifBlank { username.trim() },
                    type = AccountType.XTREAM,
                    server = normalizeServer(server),
                    username = username.trim(),
                    password = password.trim(),
                )
            }
            AccountType.M3U -> {
                if (m3uUrl.isBlank()) {
                    error = "M3U adresi gerekli."
                    return
                }
                xtreamFromM3uUrl(m3uUrl, id, name.trim())
                    ?: Account(
                        id = id,
                        name = name.trim().ifBlank { "M3U Listesi" },
                        type = AccountType.M3U,
                        m3uUrl = m3uUrl.trim(),
                    )
            }
        }
        busy = true
        scope.launch {
            try {
                Graph.repo.login(acc)
                Graph.store.saveAccount(acc)
                nav.replaceAll(screenAfterLogin())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.friendly()
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 160.dp, vertical = 40.dp)
    ) {
        Text(
            if (edit == null) "Hesap ekle" else "Hesabı düzenle",
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton(
                "Xtream Codes API",
                modifier = Modifier.focusRequester(firstFocus),
                selected = type == AccountType.XTREAM,
            ) { type = AccountType.XTREAM }
            TvButton("M3U adresi", selected = type == AccountType.M3U) { type = AccountType.M3U }
        }
        Spacer(Modifier.height(20.dp))
        TvTextField(name, { name = it }, "Hesap adı (isteğe bağlı)")
        Spacer(Modifier.height(12.dp))
        if (type == AccountType.XTREAM) {
            TvTextField(server, { server = it }, "Sunucu adresi (ör. http://ornek.com:8080)", keyboardType = KeyboardType.Uri)
            Spacer(Modifier.height(12.dp))
            TvTextField(username, { username = it }, "Kullanıcı adı")
            Spacer(Modifier.height(12.dp))
            TvTextField(
                password, { password = it }, "Şifre",
                password = true,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Done,
                onDone = { submit() },
            )
        } else {
            TvTextField(
                m3uUrl, { m3uUrl = it }, "M3U adresi (http://…)",
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
                onDone = { submit() },
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "İpucu: get.php?username=…&password=… içeren bir adres girerseniz otomatik olarak Xtream hesabına çevrilir.",
                color = Muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton(if (busy) "Bağlanılıyor…" else "Giriş yap") { submit() }
            if (Graph.store.accounts().isNotEmpty()) {
                TvButton("Vazgeç") { nav.replaceAll(Screen.Accounts) }
            }
            if (busy) CircularProgressIndicator(color = Accent, modifier = Modifier.height(32.dp))
        }
        error?.let {
            Spacer(Modifier.height(16.dp))
            Text(it, color = Color(0xFFFF6B6B))
        }
    }
}

// =============================== ANA SAYFA ===============================
@Composable
fun HomeScreen(nav: Nav) {
    val repo = Graph.repo
    val acc = repo.account
    val info = repo.userInfo
    val firstFocus = rememberInitialFocus()
    val context = LocalContext.current

    // Ana sayfa her açıldığında (en fazla 30 dakikada bir) güncelleme denetle
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        Updater.checkIfDue(context, repo.http)
    }

    // "Açılışta son kanal": oturumun ilk ana sayfa açılışında son izlenen kanalı başlat
    LaunchedEffect(Unit) {
        if (Graph.autoStartDone) return@LaunchedEffect
        Graph.autoStartDone = true
        if (!Graph.store.autoStartLive) return@LaunchedEffect
        val accId = acc?.id ?: return@LaunchedEffect
        val lastId = Graph.store.recentLive.value.firstOrNull { it.startsWith("$accId|") }?.substringAfter('|')
            ?: return@LaunchedEffect
        val chs = runCatching { repo.liveChannels() }.getOrNull() ?: return@LaunchedEffect
        val idx = chs.indexOfFirst { it.id == lastId }
        if (idx >= 0) context.play(chs.map { it.toPlayItem() }, idx)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 64.dp, vertical = 40.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("IPTV TV", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text((acc?.name ?: "") + "  ·  Profil: " + Graph.store.activeProfile.name, color = Muted)
            }
            Column(horizontalAlignment = Alignment.End) {
                if (info != null) {
                    Text(
                        "Bitiş: " + (info.expDate?.let { formatDate(it) } ?: "Süresiz"),
                        color = Muted,
                    )
                    val cons = listOfNotNull(info.activeConnections, info.maxConnections)
                    if (cons.size == 2) Text("Bağlantı: ${cons[0]} / ${cons[1]}", color = Muted)
                } else if (acc?.type == AccountType.M3U) {
                    Text("M3U listesi", color = Muted)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        UpdatePanel(showAll = false)
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(200.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            HomeTile(
                "Canlı TV", "Kanallar ve yayın akışı",
                listOf(Color(0xFF1E6BFF), Color(0xFF0E3A99)),
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRequester(firstFocus),
            ) { nav.push(Screen.LiveTv) }
            HomeTile(
                "Filmler", "İsteğe bağlı filmler",
                listOf(Color(0xFFE5484D), Color(0xFF7A1D21)),
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) { nav.push(Screen.Movies) }
            HomeTile(
                "Diziler", "Sezonlar ve bölümler",
                listOf(Color(0xFF30A46C), Color(0xFF14522F)),
                Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) { nav.push(Screen.SeriesList) }
        }
        Spacer(Modifier.height(24.dp))
        ContinueWatchingRow(Modifier.padding(bottom = 24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvButton("Profil değiştir") { nav.replaceAll(Screen.Profiles) }
            TvButton("Hesap değiştir") { nav.replaceAll(Screen.Accounts) }
            TvButton("Ayarlar") { nav.push(Screen.Settings) }
        }
    }
}

@Composable
private fun HomeTile(
    title: String,
    subtitle: String,
    colors: List<Color>,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    FocusCard(onClick = onClick, modifier = modifier, color = Color.Transparent, focusedColor = Color.Transparent, focusScale = 1.06f) { _ ->
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(colors))
                .padding(28.dp)
        ) {
            Column(Modifier.align(Alignment.BottomStart)) {
                Text(title, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text(subtitle, color = Color.White.copy(alpha = 0.8f))
            }
        }
    }
}

// =============================== AYARLAR ===============================
@Composable
fun SettingsScreen(nav: Nav) {
    val store = Graph.store
    val repo = Graph.repo
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(store.liveFormat) }
    var subtitle by remember { mutableStateOf(store.subtitleMode) }
    var audio by remember { mutableStateOf(store.audioMode) }
    var audioCompat by remember { mutableStateOf(store.audioCompat) }
    var livePreview by remember { mutableStateOf(store.livePreview) }
    var multiView by remember { mutableStateOf(store.multiView) }
    var remAuto by remember { mutableStateOf(store.reminderAutoSwitch) }
    var autoStart by remember { mutableStateOf(store.autoStartLive) }
    var buffer by remember { mutableStateOf(store.bufferMode) }
    var subSize by remember { mutableStateOf(store.subtitleSize) }
    var introSec by remember { mutableStateOf(store.introSkipSec) }
    var nextMode by remember { mutableStateOf(store.nextMode) }
    var introHint by remember { mutableStateOf(store.introHint) }
    var nextSec by remember { mutableStateOf(store.nextEpisodeSec) }

    fun setSubtitle(mode: String) {
        subtitle = mode
        store.subtitleMode = mode
        store.lastSubtitleLang = null
    }

    fun setAudio(mode: String) {
        audio = mode
        store.audioMode = mode
    }
    val firstFocus = rememberInitialFocus()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 96.dp, vertical = 48.dp)
    ) {
        Text("Ayarlar", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(32.dp))

        Text("Canlı yayın formatı (Xtream)", fontWeight = FontWeight.SemiBold)
        Text("Bazı kanallar açılmazsa diğer formatı deneyin.", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton(
                "MPEG-TS (.ts)",
                modifier = Modifier.focusRequester(firstFocus),
                selected = format == "ts",
            ) {
                if (format != "ts") {
                    format = "ts"; store.liveFormat = "ts"
                    scope.launch { repo.clearCache() }
                }
            }
            TvButton("HLS (.m3u8)", selected = format == "m3u8") {
                if (format != "m3u8") {
                    format = "m3u8"; store.liveFormat = "m3u8"
                    scope.launch { repo.clearCache() }
                }
            }
        }

        Spacer(Modifier.height(32.dp))
        Text("Canlı TV önizleme", fontWeight = FontWeight.SemiBold)
        Text("Kanal listesinde seçili kanal sağdaki küçük pencerede sessiz oynar. Sağlayıcınız tek bağlantıya izin veriyorsa ve sorun yaşarsanız kapatın.", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Açık", selected = livePreview) { livePreview = true; store.livePreview = true }
            TvButton("Kapalı", selected = !livePreview) { livePreview = false; store.livePreview = false }
        }

        Spacer(Modifier.height(32.dp))
        Text("Çoklu izleme", fontWeight = FontWeight.SemiBold)
        Text("Açıkken Canlı TV'de ekranı 2'ye veya 4'e bölüp aynı anda birden fazla kanal izleyebilirsiniz. Kanallar yine her zaman tek ekran açılır; çoklu izlemeye yalnızca siz seçerseniz geçilir. Paketinizin aynı anda birden fazla bağlantıya izin vermesi gerekir.", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Açık", selected = multiView) { multiView = true; store.multiView = true }
            TvButton("Kapalı", selected = !multiView) { multiView = false; store.multiView = false }
        }

        Spacer(Modifier.height(32.dp))
        Text("Hatırlatıcı", fontWeight = FontWeight.SemiBold)
        Text("Yayın akışında henüz başlamamış bir programda OK'e basarak hatırlatma kurulur. Başlamasına 1 dakika kala uyarı çıkar. Uygulama açıkken çalışır.", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Başlayınca kanala geç", selected = remAuto) { remAuto = true; store.reminderAutoSwitch = true }
            TvButton("Sadece uyar", selected = !remAuto) { remAuto = false; store.reminderAutoSwitch = false }
        }

        Spacer(Modifier.height(32.dp))
        Text("Açılışta son kanal", fontWeight = FontWeight.SemiBold)
        Text("Uygulama açılınca son izlediğiniz canlı kanal doğrudan başlar. Geri tuşuyla ana sayfaya dönersiniz.", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Açık", selected = autoStart) { autoStart = true; store.autoStartLive = true }
            TvButton("Kapalı", selected = !autoStart) { autoStart = false; store.autoStartLive = false }
        }

        Spacer(Modifier.height(32.dp))
        Text("Arabellek (ön yükleme)", fontWeight = FontWeight.SemiBold)
        Text("Yayınlar sık takılıyorsa artırın. Açılış birkaç saniye uzar ve canlı yayın biraz geriden gelir, ama donma azalır.", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Normal", selected = buffer == "normal") { buffer = "normal"; store.bufferMode = "normal" }
            TvButton("Yüksek", selected = buffer == "high") { buffer = "high"; store.bufferMode = "high" }
            TvButton("Çok yüksek", selected = buffer == "max") { buffer = "max"; store.bufferMode = "max" }
        }

        Spacer(Modifier.height(32.dp))
        Text("Altyazı", fontWeight = FontWeight.SemiBold)
        Text("Yalnızca video dosyasında bulunan diller seçilebilir. Oynatırken elle seçtiğiniz dil sonraki bölümlerde hatırlanır.", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Türkçe, yoksa İngilizce", selected = subtitle == "tr_en") { setSubtitle("tr_en") }
            TvButton("Sadece Türkçe", selected = subtitle == "tr") { setSubtitle("tr") }
            TvButton("Kapalı", selected = subtitle == "off") { setSubtitle("off") }
        }
        Spacer(Modifier.height(16.dp))
        Text("Altyazı boyutu (beyaz yazı, siyah kenarlık, arka plansız)", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf("s" to "Küçük", "m" to "Orta", "l" to "Büyük", "xl" to "Çok büyük").forEach { (key, label) ->
                TvButton(label, selected = subSize == key) {
                    subSize = key
                    store.subtitleSize = key
                }
            }
        }

        Spacer(Modifier.height(32.dp))
        Text("Dizi oynatma", fontWeight = FontWeight.SemiBold)
        Text("Bölüm başında \"İntroyu geç\" kutusu:", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Göster", selected = introHint) {
                introHint = true
                store.introHint = true
            }
            TvButton("Gizle (▼ menüsünde kalır)", selected = !introHint) {
                introHint = false
                store.introHint = false
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("İntroyu geç ile ne kadar ileri atlansın:", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(60, 90, 120, 150).forEach { sec ->
                TvButton("$sec sn", selected = introSec == sec) {
                    introSec = sec
                    store.introSkipSec = sec
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Bölüm sonunda \"Sonraki bölüm\":", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                "auto" to "Otomatik geç (10 sn geri sayım)",
                "button" to "Sadece düğme göster",
                "off" to "Kapalı",
            ).forEach { (key, label) ->
                TvButton(label, selected = nextMode == key) {
                    nextMode = key
                    store.nextMode = key
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("\"Sonraki bölüm\" bitime kaç saniye kala çıksın:", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(30, 60, 90, 120).forEach { sec ->
                TvButton("$sec sn kala", selected = nextSec == sec) {
                    nextSec = sec
                    store.nextEpisodeSec = sec
                }
            }
        }

        Spacer(Modifier.height(32.dp))
        Text("Ses dili", fontWeight = FontWeight.SemiBold)
        Text("Dosyada birden fazla ses varsa hangisinin önce seçileceği.", color = Muted)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Dosyanın varsayılanı", selected = audio == "orig") { setAudio("orig") }
            TvButton("Türkçe öncelikli", selected = audio == "tr") { setAudio("tr") }
        }

        Spacer(Modifier.height(32.dp))
        Text("Ses çıkışı", fontWeight = FontWeight.SemiBold)
        Text(
            "İleri-geri sarınca ses görüntüden kayıyorsa \"Uyumluluk modu\"nu deneyin. " +
                "Bu modda Dolby/DTS ses TV'ye aktarılmadan uygulama içinde çözülür; bir dosyada ses gelmezse \"Otomatik\"e dönün.",
            color = Muted,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Otomatik", selected = !audioCompat) {
                audioCompat = false
                store.audioCompat = false
            }
            TvButton("Uyumluluk modu", selected = audioCompat) {
                audioCompat = true
                store.audioCompat = true
            }
        }

        Spacer(Modifier.height(32.dp))
        Text("Veriler", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Listeleri yenile") {
                scope.launch {
                    repo.clearCache()
                    Toast.makeText(context, "Listeler bir sonraki açılışta sunucudan yeniden çekilecek.", Toast.LENGTH_LONG).show()
                }
            }
            TvButton("Hesap değiştir") { nav.replaceAll(Screen.Accounts) }
        }

        Spacer(Modifier.height(32.dp))
        Text("Güncelleme", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        UpdatePanel(showAll = true)

        Spacer(Modifier.height(32.dp))
        Text("Kumanda ipuçları", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("• Kanal veya filmde OK tuşunu basılı tutmak favorilere ekler/çıkarır.", color = Muted)
        Text("• Canlı yayında yukarı/aşağı veya CH+/CH− ile kanal değiştirilir.", color = Muted)
        Text("• Oynatıcıda OK ile kontroller ve sağ üstte görüntü/ses/altyazı bilgisi açılır.", color = Muted)
        Text("• Dizi/filmde kontroller kapalıyken ▼ (aşağı) tuşu: ses, altyazı, intro geçme ve sonraki bölüm menüsü.", color = Muted)
        Text("• Bölüm başında sağ altta \"İntroyu geç\" çıkınca OK'a basın.", color = Muted)
        Text("• Dizi/filmde kontroller kapalıyken sağ/sol: 10 sn sar (basılı tutunca 30 sn adım).", color = Muted)
    }
}
