package de.hoerblatt

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private val digits = Regex("[0-9]+")
private fun sortKey(track: Track) = digits.replace(track.name.lowercase()) { it.value.padStart(16, '0') }

@Composable
fun ColumnScope.Import(back: () -> Unit, book: Book? = null, save: (String, List<Track>) -> Unit = Library::add) {
    val context = LocalContext.current
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    var allowed by remember { mutableStateOf(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) }
    var review by remember { mutableStateOf(book != null) }
    var query by remember { mutableStateOf("") }
    var files by remember { mutableStateOf(emptyList<Track>()) }
    val chosen = remember { book?.tracks.orEmpty().toMutableStateList() }
    var title by remember { mutableStateOf(book?.title.orEmpty()) }
    var separate by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var warning by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val grant = rememberLauncherForActivityResult(RequestPermission()) { allowed = it }
    val picker = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            val docs = withContext(Dispatchers.IO) {
                uris.mapNotNull { runCatching { context.document(it) }.getOrNull() }
            }
            warning = if (docs.size < uris.size) "Einige Dateien konnten nicht gelesen werden." else ""
            files = (docs + files).distinctBy { it.uri }
            val fresh = docs.distinctBy { it.uri }.filter { t -> chosen.none { it.uri == t.uri } }
            chosen.addAll(fresh.sortedBy(::sortKey))
            if (fresh.isEmpty() && docs.isNotEmpty()) warning = "Schon im Buch enthalten."
            busy = false
        }
    }
    LaunchedEffect(allowed) {
        if (allowed && book == null) {
            val found = withContext(Dispatchers.IO) { runCatching { context.scan() } }
            files = (files + found.getOrDefault(emptyList())).distinctBy { it.uri }
            if (found.isFailure) warning = "Audioliste nicht verfügbar. Nutze die Dateiauswahl."
        }
    }
    val goBack = { if (review && book == null) review = false else back() }
    BackHandler(onBack = goBack)
    TextButton(goBack) { Text(if (book != null) "Abbrechen" else if (review) "‹  Auswahl ändern" else "‹  Bücherregal") }
    Heading(if (book != null) "Buch bearbeiten" else if (review) "Buch anlegen" else "Audio auswählen")
    if (warning.isNotEmpty()) Text(warning, color = accent)
    if (!review) {
        val visible = remember(files, query) { files.filter {
            it.name.contains(query, true) || it.folder.contains(query, true)
        } }
        LazyColumn(Modifier.weight(1f)) {
            item {
                if (!allowed) Button({ grant.launch(permission) }) { Text("Geräteaudio anzeigen") }
                OutlinedButton({ picker.launch(audioTypes) }, enabled = !busy) { Text("Dateien durchsuchen …") }
                if (busy) LinearProgressIndicator()
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                    label = { Text("Dateiname oder Ordner") }, singleLine = true)
                if (visible.isNotEmpty()) TextButton({ chosen.addAll(visible.filterNot { t -> chosen.any { it.uri == t.uri } }) }) {
                    Text("Alle Treffer auswählen (${visible.size})")
                }
            }
            items(visible, key = { it.uri }) { t ->
                val checked = chosen.any { it.uri == t.uri }
                Row(Modifier.fillMaxWidth().clickable { if (checked) chosen.removeAll { it.uri == t.uri } else chosen.add(t) }
                    .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, null, Modifier.padding(end = 14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.name)
                        Text("${time(t.length)}  ${t.folder}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Button({
            chosen.sortBy(::sortKey)
            title = if (chosen.size == 1) chosen.first().title else chosen.first().folder.substringAfterLast('/')
            separate = false
            review = true
        }, Modifier.fillMaxWidth(), enabled = chosen.isNotEmpty() && !busy) { Text("Weiter (${chosen.size})") }
    } else {
        LazyColumn(Modifier.weight(1f)) {
            item {
                if (book == null && chosen.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(separate, { separate = it }); Text("Eine Datei pro Buch")
                }
                if (!separate) OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(),
                    label = { Text("Buchtitel") }, singleLine = true)
                if (!separate) {
                    OutlinedButton({ picker.launch(audioTypes) }, enabled = !busy) { Text("＋ Kapitel hinzufügen") }
                    if (busy) LinearProgressIndicator()
                }
            }
            itemsIndexed(chosen, key = { _, t -> t.uri }) { i, t ->
                Column(Modifier.padding(vertical = 6.dp)) {
                    OutlinedTextField(t.label, { chosen[i] = t.copy(label = it) }, Modifier.fillMaxWidth(),
                        label = { Text(if (separate) "Buchtitel" else "Kapitel ${i+1}") },
                        placeholder = { Text(t.title) }, supportingText = { Text(t.name) }, singleLine = true)
                    if (!separate && chosen.size > 1) Row {
                        TextButton({ chosen.add(i-1, chosen.removeAt(i)) }, enabled = i > 0) { Text("↑ Hoch") }
                        TextButton({ chosen.add(i+1, chosen.removeAt(i)) }, enabled = i < chosen.lastIndex) { Text("↓ Runter") }
                        TextButton({ chosen.removeAt(i) }) { Text("Entfernen", color = accent) }
                    }
                }
            }
        }
        Button({
            val tracks = chosen.map { it.copy(label = it.label.trim()) }
            if (separate) tracks.forEach { Library.add(it.title, listOf(it)) }
            else save(title.trim(), tracks)
            back()
        }, Modifier.fillMaxWidth(), enabled = !busy && (separate || title.isNotBlank())) {
            Text(if (book == null) "Ins Bücherregal" else "Änderungen speichern")
        }
    }
}
