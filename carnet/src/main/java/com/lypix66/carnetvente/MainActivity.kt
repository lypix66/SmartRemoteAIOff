package com.lypix66.carnetvente

import android.Manifest
import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import kotlin.math.abs

private val Bg = Color(0xFF08080D)
private val CardC = Color(0xFF15151F)
private val Green = Color(0xFF22C55E)
private val Violet = Color(0xFF8B5CF6)
private val Muted = Color(0xFF9CA3AF)
private val Red = Color(0xFFF87171)
private val Amber = Color(0xFFFBBF24)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ReminderWorker.schedule(this)
        val repo = Repository(applicationContext)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Violet, background = Bg, surface = CardC)) { App(repo) }
        }
    }
}

private enum class Tab(val label: String) { STOCK("Stock"), STATS("Stats"), TEMPLATES("Modèles"), SETTINGS("Réglages") }

private fun statusColor(s: Status) = when (s) { Status.STOCK -> Muted; Status.LISTED -> Amber; Status.SOLD -> Green; Status.SHIPPED -> Violet }
private fun fmtDate(v: Long?) = v?.let { DateFormat.getDateInstance(DateFormat.SHORT).format(Date(it)) } ?: "—"

private fun copy(context: Context, label: String, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label copié", Toast.LENGTH_SHORT).show()
}

@Composable
private fun App(repo: Repository) {
    val context = LocalContext.current
    var tab by remember { mutableStateOf(Tab.STOCK) }
    var editing by remember { mutableStateOf<Item?>(null) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }

    editing?.let { item ->
        BackHandler { editing = null }
        EditScreen(repo, item, onClose = { editing = null })
        return
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = CardC) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = { Icon(when (t) { Tab.STOCK -> Icons.Rounded.Inventory2; Tab.STATS -> Icons.Rounded.BarChart; Tab.TEMPLATES -> Icons.Rounded.Description; Tab.SETTINGS -> Icons.Rounded.Settings }, t.label) },
                        label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Violet.copy(alpha = 0.3f)),
                    )
                }
            }
        },
        floatingActionButton = {
            if (tab == Tab.STOCK) FloatingActionButton(onClick = { editing = Item() }, containerColor = Violet) { Icon(Icons.Rounded.Add, "Ajouter", tint = Color.White) }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.STOCK -> StockScreen(repo) { editing = it }
                Tab.STATS -> StatsScreen(repo) { editing = it }
                Tab.TEMPLATES -> TemplatesScreen(repo)
                Tab.SETTINGS -> SettingsScreen(repo, context)
            }
        }
    }
}

@Composable
private fun Header(title: String, subtitle: String? = null) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp)) {
        Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        subtitle?.let { Text(it, color = Muted, fontSize = 13.sp) }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, color: Color = Violet, onClick: () -> Unit) {
    Text(text, color = Color.White, fontSize = 13.sp, maxLines = 1, modifier = Modifier.clip(RoundedCornerShape(16.dp))
        .background(if (selected) color else CardC).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp))
}

@Composable
private fun Thumb(path: String?, size: Int) {
    val bmp = remember(path) { path?.let { BitmapFactory.decodeFile(it, BitmapFactory.Options().apply { inSampleSize = 4 }) } }
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF22222E)), contentAlignment = Alignment.Center) {
        if (bmp != null) Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Rounded.Inventory2, null, tint = Muted)
    }
}

@Composable
private fun StockScreen(repo: Repository, onOpen: (Item) -> Unit) {
    val items by repo.items.collectAsState()
    val settings by repo.settings.collectAsState()
    var filter by remember { mutableStateOf<Status?>(null) }
    var query by remember { mutableStateOf("") }
    val shown = items.filter { filter == null || it.status == filter }
        .filter { query.isBlank() || listOf(it.name, it.brand, it.category, it.platform).any { f -> f.contains(query, true) } }
        .sortedByDescending { it.id }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Header("Mon stock", "${items.count { !it.isSold }} en stock · ${items.count { it.isSold }} vendus")
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, placeholder = { Text("Rechercher") })
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("Tout (${items.size})", filter == null) { filter = null }
            Status.entries.forEach { s -> Chip("${s.label} (${items.count { it.status == s }})", filter == s, statusColor(s)) { filter = if (filter == s) null else s } }
        }
        if (shown.isEmpty()) Text(if (items.isEmpty()) "Ajoute ton premier article avec le bouton +" else "Aucun article.", color = Muted, modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { item ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardC).clickable { onOpen(item) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Thumb(item.photos.firstOrNull(), 60)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.name.ifBlank { "Sans nom" }, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(item.brand, item.size, item.platform).filter { it.isNotBlank() }.joinToString(" · "), color = Muted, fontSize = 12.sp, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.status.label, color = statusColor(item.status), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            item.daysListed()?.let { d -> Text("· ${d} j", color = if (d >= settings.staleDays) Red else Muted, fontSize = 12.sp) }
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val profit = item.profit
                        if (profit != null) Text((if (profit >= 0) "+" else "") + money(profit), color = if (profit >= 0) Green else Red, fontWeight = FontWeight.Bold)
                        else Text(item.listedPrice?.let { money(it) } ?: item.purchasePrice?.let { "Achat " + money(it) } ?: "", color = Color.White, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun MoneyField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(value, { onChange(it.filter { c -> c.isDigit() || c == ',' || c == '.' }) }, modifier, label = { Text(label) },
        suffix = { Text("€") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}

@Composable
private fun DateField(label: String, value: Long?, onChange: (Long) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier.clip(RoundedCornerShape(8.dp)).background(CardC).clickable {
        val c = Calendar.getInstance().apply { timeInMillis = value ?: System.currentTimeMillis() }
        DatePickerDialog(context, { _, y, m, d -> onChange(Calendar.getInstance().apply { set(y, m, d, 12, 0) }.timeInMillis) },
            c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
    }.padding(12.dp)) {
        Text(label, color = Muted, fontSize = 11.sp)
        Text(fmtDate(value), color = Color.White)
    }
}

private fun Double?.str() = this?.let { if (it % 1.0 == 0.0) it.toLong().toString() else "%.2f".format(java.util.Locale.FRANCE, it) } ?: ""

@Composable
private fun EditScreen(repo: Repository, original: Item, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val templates by repo.templates.collectAsState()
    var item by remember { mutableStateOf(original) }
    var purchase by remember { mutableStateOf(original.purchasePrice.str()) }
    var listed by remember { mutableStateOf(original.listedPrice.str()) }
    var sold by remember { mutableStateOf(original.soldPrice.str()) }
    var fees by remember { mutableStateOf(original.fees.str()) }
    var shipping by remember { mutableStateOf(original.shippingCost.str()) }
    var camera by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var listing by remember { mutableStateOf<Pair<String, String>?>(null) }
    val isNew = repo.get(original.id) == null

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            withContext(Dispatchers.IO) { importImage(context, uri, repo.newPhotoFile()) }?.let { item = item.copy(photos = item.photos + it) }
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) camera = true }

    fun current() = item.copy(
        purchasePrice = parseMoney(purchase), listedPrice = parseMoney(listed), soldPrice = parseMoney(sold),
        fees = parseMoney(fees), shippingCost = parseMoney(shipping),
    )

    fun setStatus(s: Status) {
        val now = System.currentTimeMillis()
        item = item.copy(
            status = s,
            listedDate = if (s != Status.STOCK) item.listedDate ?: now else item.listedDate,
            soldDate = if (s == Status.SOLD || s == Status.SHIPPED) item.soldDate ?: now else null,
        )
        if ((s == Status.SOLD || s == Status.SHIPPED) && sold.isBlank()) sold = listed
    }

    if (camera) {
        BackHandler { camera = false }
        CameraCapture(newFile = { repo.newPhotoFile() }, onPhoto = { item = item.copy(photos = item.photos + it); camera = false }, onClose = { camera = false })
        return
    }

    Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(4.dp)) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour", tint = Color.White) }
            Text(if (isNew) "Nouvel article" else "Article", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!isNew) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Rounded.Delete, "Supprimer", tint = Red) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item.photos.forEach { p ->
                    Box {
                        Thumb(p, 96)
                        Icon(Icons.Rounded.Close, "Retirer", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).size(22.dp).clip(CircleShape)
                            .background(Color(0xAA000000)).clickable { item = item.copy(photos = item.photos - p); File(p).delete() })
                    }
                }
                Column(Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)).background(CardC).clickable { cameraPermission.launch(Manifest.permission.CAMERA) },
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CameraAlt, null, tint = Color.White); Text("Photo", color = Muted, fontSize = 12.sp)
                }
                Column(Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)).background(CardC).clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.PhotoLibrary, null, tint = Color.White); Text("Galerie", color = Muted, fontSize = 12.sp)
                }
            }
            OutlinedTextField(item.name, { item = item.copy(name = it) }, Modifier.fillMaxWidth(), label = { Text("Article *") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(item.brand, { item = item.copy(brand = it) }, Modifier.weight(1f), label = { Text("Marque") }, singleLine = true)
                OutlinedTextField(item.size, { item = item.copy(size = it) }, Modifier.weight(1f), label = { Text("Taille") }, singleLine = true)
            }
            OutlinedTextField(item.category, { item = item.copy(category = it) }, Modifier.fillMaxWidth(), label = { Text("Catégorie") }, singleLine = true)
            Text("État", color = Muted, fontSize = 13.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CONDITIONS.forEach { c -> Chip(c, item.condition == c) { item = item.copy(condition = c) } }
            }

            Text("ACHAT", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MoneyField("Prix d'achat", purchase, { purchase = it }, Modifier.weight(1f))
                DateField("Date d'achat", item.purchaseDate, { item = item.copy(purchaseDate = it) }, Modifier.weight(1f))
            }
            OutlinedTextField(item.purchasePlace, { item = item.copy(purchasePlace = it) }, Modifier.fillMaxWidth(), label = { Text("Où acheté (brocante, Vinted, Emmaüs…)") }, singleLine = true)

            Text("VENTE", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Status.entries.forEach { s -> Chip(s.label, item.status == s, statusColor(s)) { setStatus(s) } }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PLATFORMS.forEach { p -> Chip(p, item.platform == p) { item = item.copy(platform = if (item.platform == p) "" else p) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MoneyField("Prix affiché", listed, { listed = it }, Modifier.weight(1f))
                if (item.status != Status.STOCK) DateField("Mis en vente le", item.listedDate, { item = item.copy(listedDate = it) }, Modifier.weight(1f))
            }
            if (item.isSold) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    MoneyField("Prix de vente", sold, { sold = it }, Modifier.weight(1f))
                    DateField("Vendu le", item.soldDate, { item = item.copy(soldDate = it) }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoneyField("Frais / commission", fees, { fees = it }, Modifier.weight(1f))
                    MoneyField("Envoi payé par moi", shipping, { shipping = it }, Modifier.weight(1f))
                }
                current().profit?.let { p ->
                    Text("Bénéfice : " + (if (p >= 0) "+" else "") + money(p), color = if (p >= 0) Green else Red, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            OutlinedTextField(item.notes, { item = item.copy(notes = it) }, Modifier.fillMaxWidth(), label = { Text("Notes") }, minLines = 2)
            if (templates.isNotEmpty()) {
                Text("RÉDIGER L'ANNONCE", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    templates.forEach { t -> Chip(t.name, false) { listing = t.fill(current()) } }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Button(
            onClick = { repo.upsert(current().copy(name = item.name.trim())); onClose() }, enabled = item.name.isNotBlank(),
            modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp), colors = ButtonDefaults.buttonColors(containerColor = Violet),
        ) { Text("Enregistrer", fontWeight = FontWeight.Bold) }
    }

    listing?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { listing = null }, containerColor = CardC,
            title = { Text(title) },
            text = { Text(body, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { copy(context, "Annonce", "$title\n\n$body"); listing = null }) { Text("Copier") } },
            dismissButton = { TextButton(onClick = { copy(context, "Titre", title) }) { Text("Copier le titre") } },
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false }, containerColor = CardC,
        title = { Text("Supprimer cet article ?") }, text = { Text("Ses photos seront aussi supprimées.") },
        confirmButton = { TextButton(onClick = { repo.delete(original.id); confirmDelete = false; onClose() }) { Text("Supprimer", color = Red) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )
}

@Composable
private fun StatCard(label: String, value: String, color: Color = Color.White, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(CardC).padding(14.dp)) {
        Text(label, color = Muted, fontSize = 12.sp)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatsScreen(repo: Repository, onOpen: (Item) -> Unit) {
    val items by repo.items.collectAsState()
    val settings by repo.settings.collectAsState()
    val s = remember(items, settings) { StatsCalculator.compute(items, settings.staleDays) }
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Header("Statistiques")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Bénéfice total", (if (s.profit >= 0) "+" else "") + money(s.profit), if (s.profit >= 0) Green else Red, Modifier.weight(1f))
                StatCard("Chiffre d'affaires", money(s.revenue), modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Total investi", money(s.invested), modifier = Modifier.weight(1f))
                StatCard("Stock (valeur d'achat)", money(s.stockValue), modifier = Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Vendus", "${s.soldCount}", modifier = Modifier.weight(1f))
                StatCard("Délai moyen de vente", s.avgDaysToSell?.let { "%.0f j".format(it) } ?: "—", modifier = Modifier.weight(1f))
            }

            Text("BÉNÉFICE PAR MOIS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
            val maxAbs = s.byMonth.maxOfOrNull { abs(it.second) }?.takeIf { it > 0 } ?: 1.0
            Row(Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(18.dp)).background(CardC).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                s.byMonth.forEach { (label, v) ->
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().height((90 * abs(v) / maxAbs).dp.coerceAtLeast(2.dp)).clip(RoundedCornerShape(4.dp)).background(if (v >= 0) Green else Red))
                        Text(label.take(2), color = Muted, fontSize = 9.sp)
                    }
                }
            }

            if (s.byPlatform.isNotEmpty()) {
                Text("BÉNÉFICE PAR PLATEFORME", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardC).padding(14.dp)) {
                    s.byPlatform.forEach { (p, v) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(p, color = Color.White, modifier = Modifier.weight(1f))
                            Text((if (v >= 0) "+" else "") + money(v), color = if (v >= 0) Green else Red, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Text("ARTICLES QUI DORMENT (≥ ${settings.staleDays} J EN VENTE)", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
            if (s.dormant.isEmpty()) Text("Aucun, bravo 👌", color = Muted)
            s.dormant.forEach { item ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardC).clickable { onOpen(item) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Thumb(item.photos.firstOrNull(), 44); Spacer(Modifier.width(10.dp))
                    Text(item.name, color = Color.White, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("${item.daysListed()} j", color = Red, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun TemplatesScreen(repo: Repository) {
    val templates by repo.templates.collectAsState()
    var editing by remember { mutableStateOf<Template?>(null) }
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Header("Modèles d'annonce", "Variables : {nom} {marque} {taille} {etat} {categorie} {prix}")
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(templates, key = { it.id }) { t ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardC).clickable { editing = t }.padding(14.dp)) {
                    Text(t.name, color = Color.White, fontWeight = FontWeight.Bold)
                    Text(t.title, color = Violet, fontSize = 13.sp)
                    Text(t.body, color = Muted, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
            item { TextButton(onClick = { editing = Template(name = "Nouveau modèle", title = "{marque} {nom}", body = "") }) { Text("+ Nouveau modèle") } }
        }
    }
    editing?.let { t ->
        var name by remember(t.id) { mutableStateOf(t.name) }
        var title by remember(t.id) { mutableStateOf(t.title) }
        var body by remember(t.id) { mutableStateOf(t.body) }
        AlertDialog(
            onDismissRequest = { editing = null }, containerColor = CardC,
            title = { Text("Modèle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nom du modèle") }, singleLine = true)
                    OutlinedTextField(title, { title = it }, label = { Text("Titre") })
                    OutlinedTextField(body, { body = it }, label = { Text("Description") }, minLines = 4)
                }
            },
            confirmButton = { TextButton(onClick = { repo.upsertTemplate(t.copy(name = name, title = title, body = body)); editing = null }) { Text("Enregistrer") } },
            dismissButton = { TextButton(onClick = { repo.deleteTemplate(t.id); editing = null }) { Text("Supprimer", color = Red) } },
        )
    }
}

@Composable
private fun SettingsScreen(repo: Repository, context: Context) {
    val settings by repo.settings.collectAsState()
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(CsvExport.build(repo.items.value).toByteArray(Charsets.UTF_8)) } }.isSuccess
            }
            Toast.makeText(context, if (ok) "Export terminé" else "Échec de l'export", Toast.LENGTH_SHORT).show()
        }
    }
    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState())) {
        Header("Réglages")
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardC).padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Rappels", color = Color.White, fontWeight = FontWeight.Bold)
                        Text("Annonces qui ne partent pas, colis à expédier (vérifié une fois par jour)", color = Muted, fontSize = 12.sp)
                    }
                    Switch(settings.remindersOn, { repo.updateSettings(settings.copy(remindersOn = it)) })
                }
                Text("Annonce « qui dort » après ${settings.staleDays} jours", color = Color.White, modifier = Modifier.padding(top = 10.dp))
                Slider(settings.staleDays.toFloat(), { repo.updateSettings(settings.copy(staleDays = it.toInt())) }, valueRange = 3f..60f)
                Text("Rappel d'expédition après ${settings.shipReminderDays} jour(s)", color = Color.White)
                Slider(settings.shipReminderDays.toFloat(), { repo.updateSettings(settings.copy(shipReminderDays = it.toInt())) }, valueRange = 1f..7f)
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(CardC).padding(14.dp)) {
                Text("Export", color = Color.White, fontWeight = FontWeight.Bold)
                Text("Fichier CSV lisible par Excel, Google Sheets ou LibreOffice.", color = Muted, fontSize = 12.sp)
                Button(onClick = { export.launch("carnet-de-vente.csv") }, modifier = Modifier.padding(top = 8.dp), colors = ButtonDefaults.buttonColors(containerColor = Violet)) {
                    Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Exporter en CSV")
                }
            }
            Text("Tes données restent sur ce téléphone (et dans ta sauvegarde Google si elle est activée).", color = Muted, fontSize = 12.sp)
        }
    }
}
