package de.hoerblatt

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.media3.common.Player
import androidx.media3.session.*
import kotlinx.coroutines.*

val ink = Color(0xff134d43)
val paper = Color(0xfffaf7ef)
val accent = Color(0xffa74423)
val audioTypes get() = arrayOf("audio/*", "application/ogg", "video/mp4")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Library.init(this)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = ink, secondary = accent, surface = paper)) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
                        App()
                    }
                }
            }
        }
    }
}

@Composable
fun ColumnScope.App() {
    val context = LocalContext.current
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var failed by remember { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf("shelf") }
    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, Playback::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching { future.get() }.onSuccess { controller = it }.onFailure { failed = true }
        }, androidx.core.content.ContextCompat.getMainExecutor(context))
        onDispose { MediaController.releaseFuture(future) }
    }
    val player = controller
    if (player == null) {
        if (failed) Text("Wiedergabedienst nicht erreichbar. Bitte App neu starten.") else CircularProgressIndicator()
        return
    }
    val back = { page = "shelf" }
    BackHandler(page != "shelf", back)
    val book = Library.books[page]
    var editing by remember(page) { mutableStateOf(false) }
    when {
        page == "import" -> Import(back)
        book != null && editing -> Import({ editing = false }, book) { title, order ->
            val latest = Library.books.getValue(book.id)
            val active = player.currentMediaItemIndex.takeIf { it in latest.tracks.indices } ?: latest.chapter
            val updated = latest.edited(title, order, active, player.currentPosition)
            val resume = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            Library.store(updated)
            player.load(updated, resume)
        }
        book != null -> Reader(book, player, back) { editing = true }
        else -> Shelf({ page = "import" }) {
            if (player.currentMediaItem?.mediaId?.substringBefore(':') != it.id) player.load(it)
            page = it.id
        }
    }
}

fun time(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
}

@Composable
fun Heading(text: String) = Text(text, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
    fontSize = 30.sp, lineHeight = 36.sp, color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis)

@Composable
fun Shelf(add: () -> Unit, open: (Book) -> Unit) {
    var archive by rememberSaveable { mutableStateOf(false) }
    val books = Library.books.values.filter { it.hidden == archive }.sortedBy { it.title.lowercase() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("H Ö R B L A T T", Modifier.weight(1f), color = accent, fontWeight = FontWeight.Bold)
        TextButton({ archive = !archive }) { Text(if (archive) "Zum Regal" else "Archiv") }
    }
    Heading(if (archive) "Archiv" else "Mein Bücherregal")
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (books.isEmpty()) item {
                Text(if (archive) "Entfernte Titel behalten hier ihren Hörstand."
                    else "Wähle eine Audiodatei oder fasse mehrere Kapitel zu deinem ersten Hörbuch zusammen.")
            }
            items(books, key = { it.id }) { book ->
                Row(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp))
                    .clickable { if (archive) Library.store(book.copy(hidden = false)) else open(book) }
                    .padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp, 80.dp).background(if (book.title.hashCode() % 2 == 0) ink else accent,
                        RoundedCornerShape(3.dp, 9.dp, 9.dp, 3.dp)), contentAlignment = Alignment.Center) {
                        Text(book.title.take(1).uppercase(), color = paper, fontSize = 32.sp, fontFamily = FontFamily.Serif)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(book.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("Kapitel ${book.chapter + 1}/${book.tracks.size}  ·  ${time(book.elapsed)}", fontSize = 13.sp)
                        if (archive) Text("Wiederherstellen", color = ink)
                        else LinearProgressIndicator(progress = { (book.elapsed.toFloat() / book.duration.coerceAtLeast(1)).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (!archive) Button(add, Modifier.fillMaxWidth().padding(bottom = 14.dp).heightIn(min = 54.dp)) {
            Text("＋  Hörbuch hinzufügen")
        }
    }
}

@Composable
fun Reader(book: Book, player: Player, back: () -> Unit, edit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(book.chapter) }
    var position by remember { mutableLongStateOf(book.position) }
    var drag by remember(index) { mutableStateOf<Float?>(null) }
    var replace by rememberSaveable { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val new = withContext(Dispatchers.IO) { runCatching { context.document(uri) }.getOrNull() }
            if (new == null) {
                android.widget.Toast.makeText(context, "Datei nicht lesbar", android.widget.Toast.LENGTH_LONG).show()
            } else {
                val latest = Library.books.getValue(book.id)
                val updated = latest.copy(tracks = latest.tracks.toMutableList().apply {
                    set(replace, new.copy(label = latest.tracks[replace].label))
                })
                Library.store(updated)
                player.load(updated)
            }
        }
    }
    LaunchedEffect(book.id, player) {
        if (player.currentMediaItem?.mediaId?.substringBefore(':') != book.id) player.load(book)
        while (true) {
            index = player.currentMediaItemIndex.coerceIn(book.tracks.indices)
            position = player.currentPosition
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            error = player.playerError != null
            delay(250)
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(back) { Text("‹  Bücherregal") }
        Spacer(Modifier.weight(1f))
        Box {
            TextButton({ menu = true }) { Text("Mehr  ⋮") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Buch bearbeiten") }, { menu = false; edit() })
                DropdownMenuItem({ Text("Kapiteldatei neu zuordnen") }, {
                    menu = false; replace = index; picker.launch(audioTypes)
                })
                DropdownMenuItem({ Text("Fortschritt zurücksetzen") }, { menu = false; reset = true })
                DropdownMenuItem({ Text("Ins Archiv verschieben") }, {
                    player.pause(); player.clearMediaItems()
                    Library.store(book.copy(hidden = true)); back()
                })
            }
        }
    }
    if (reset) AlertDialog(onDismissRequest = { reset = false }, title = { Text("Von vorn beginnen?") },
        text = { Text("Der Hörstand dieses Buchs wird gelöscht.") },
        confirmButton = { TextButton({
            player.pause(); player.seekTo(0, 0); Library.store(book.reset()); reset = false
        }) { Text("Zurücksetzen") } }, dismissButton = { TextButton({ reset = false }) { Text("Abbrechen") } })
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Heading(book.title) }
        item {
            val track = book.tracks[index]
            Text("KAPITEL ${index + 1} VON ${book.tracks.size}", color = accent, fontWeight = FontWeight.Bold)
            Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val duration = track.length.coerceAtLeast(1).toFloat()
            Slider(value = drag ?: position.toFloat().coerceIn(0f, duration), onValueChange = { drag = it },
                valueRange = 0f..duration, onValueChangeFinished = {
                    drag?.let { player.seekTo(index, it.toLong()) }; drag = null
                })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(time(drag?.toLong() ?: position)); Text(time(track.length))
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ player.jump(book, -15000) }, contentPadding = PaddingValues(12.dp)) { Text("−15 s") }
                Button({
                    when {
                        player.playbackState == Player.STATE_ENDED -> { player.seekTo(0, 0); player.play() }
                        playing -> player.pause()
                        else -> { player.prepare(); player.play() }
                    }
                }, Modifier.size(72.dp), contentPadding = PaddingValues(0.dp)) {
                    Icon(painterResource(if (playing) R.drawable.stop else R.drawable.play),
                        if (playing) "Anhalten" else "Abspielen", Modifier.size(40.dp))
                }
                OutlinedButton({ player.jump(book, 15000) }, contentPadding = PaddingValues(12.dp)) { Text("+15 s") }
            }
            if (error) {
                Text("Wiedergabe fehlgeschlagen. Prüfe Dateizugriff und Audioformat.", color = accent)
                TextButton({ replace = index; picker.launch(audioTypes) }) { Text("Datei erneut zuordnen") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Kapitel  ·  ${time(book.duration)}", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                TextButton(edit) { Text("Bearbeiten") }
            }
        }
        itemsIndexed(book.tracks) { i, t ->
            Row(Modifier.fillMaxWidth().background(if (i == index) Color(0xffdcebe1) else Color.White, RoundedCornerShape(12.dp))
                .clickable { player.seekTo(i, 0); player.prepare(); player.play() }.padding(14.dp)) {
                Text("${i+1}.  ${t.title}", Modifier.weight(1f)); Text(time(t.length))
            }
        }
    }
}
