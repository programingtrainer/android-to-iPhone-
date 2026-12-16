package com.nexa.messenger

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.*
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Ink = Color(0xFF101426)
private val Muted = Color(0xFF858BA1)
private val Violet = Color(0xFF7667F8)
private val Cyan = Color(0xFF49D7D0)
private val Canvas = Color(0xFFF7F8FC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("nexa_messages", "Nexa messages", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1201)
        }
        setContent { NexaApp() }
    }
}

@Composable
private fun NexaApp() {
    val context = LocalContext.current
    val api = remember { NexaApi(context) }
    val prefs = remember { context.getSharedPreferences("nexa_session", Context.MODE_PRIVATE) }
    var conversationId by remember { mutableStateOf(prefs.getString("conversation_id", null)) }
    var screen by remember { mutableStateOf(if (conversationId == null) "pair" else "devices") }
    MaterialTheme(colorScheme = lightColorScheme(primary = Violet, background = Canvas, surface = Color.White)) {
        Surface(Modifier.fillMaxSize(), color = Canvas) {
            AnimatedContent(screen, label = "screen", transitionSpec = { fadeIn() togetherWith fadeOut() }) { target ->
                when (target) {
                    "chat" -> conversationId?.let { ChatScreen(api, it, onBack = { screen = "devices" }) }
                    "devices" -> DeviceListScreen(api,
                        onAdd = { screen = "pair" },
                        onOpen = { id -> conversationId = id; prefs.edit().putString("conversation_id", id).apply(); screen = "chat" },
                        onSignOut = { api.signOut(); conversationId = null; screen = "pair" })
                    else -> PairScreen(api, onPaired = { id ->
                        prefs.edit().putString("conversation_id", id).apply()
                        conversationId = id
                        screen = "chat"
                    })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceListScreen(api: NexaApi, onAdd: () -> Unit, onOpen: (String) -> Unit, onSignOut: () -> Unit) {
    var devices by remember { mutableStateOf<List<NexaConversation>>(emptyList()) }
    var selected by remember { mutableStateOf<NexaConversation?>(null) }
    var renameTarget by remember { mutableStateOf<NexaConversation?>(null) }
    var renameText by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { api.getConversations() }.onSuccess { devices = it }.onFailure { feedback = it.message }
            delay(5000)
        }
    }
    Column(Modifier.fillMaxSize().background(Canvas).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Nexa", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                Text("Your connected devices", color = Muted, fontSize = 12.sp)
            }
            TextButton(onClick = onSignOut) { Text("Sign out", color = Muted) }
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("Add device") }
        Spacer(Modifier.height(16.dp))
        if (devices.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.WifiTethering, null, tint = Violet, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("No paired devices yet", color = Ink, fontWeight = FontWeight.Bold)
                    Text("Add another device to start chatting.", color = Muted, fontSize = 12.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(devices, key = { it.conversationId }) { device ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White)
                        .combinedClickable(onClick = { onOpen(device.conversationId) }, onLongClick = { selected = device })
                        .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).clip(CircleShape).background(Color(0xFFE9E8FF)), contentAlignment = Alignment.Center) {
                            Text(device.peerName.take(1).uppercase(), color = Violet, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(device.peerName, color = Ink, fontWeight = FontWeight.Bold)
                            Text(if (device.online) "Online" else if (device.lastSeenAt > 0) "Last seen " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(device.lastSeenAt)) else "Offline", color = if (device.online) Color(0xFF249E7C) else Muted, fontSize = 11.sp)
                        }
                        Text("›", color = Violet, fontSize = 25.sp)
                    }
                }
            }
        }
        feedback?.let { Text(it, color = Color(0xFFB94D4D), fontSize = 11.sp) }
    }
    selected?.let { device ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(device.peerName) },
            text = { Text("Manage this paired device.") },
            confirmButton = {
                Column {
                    TextButton(onClick = { renameTarget = device; renameText = device.peerName; selected = null }) { Text("Rename device") }
                    TextButton(onClick = { scope.launch { runCatching { api.clearChat(device.conversationId) }.onSuccess { feedback = "Chat history deleted" }.onFailure { feedback = it.message }; selected = null } }) { Text("Delete chat history") }
                    TextButton(onClick = { scope.launch { runCatching { api.removePairedDevice(device.conversationId) }.onSuccess { devices = devices.filterNot { it.conversationId == device.conversationId }; feedback = "Device removed" }.onFailure { feedback = it.message }; selected = null } }) { Text("Remove paired device", color = Color.Red) }
                }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } })
    }
    renameTarget?.let { device ->
        AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text("Rename chat") },
            text = { OutlinedTextField(renameText, { renameText = it }, label = { Text("Device name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { scope.launch { runCatching { api.renameChatDevice(device.conversationId, renameText) }.onSuccess { feedback = "Name updated" }.onFailure { feedback = it.message }; renameTarget = null } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } })
    }
}

@Composable
private fun PairScreen(api: NexaApi, onPaired: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var code by remember { mutableStateOf("") }
    var generatedCode by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Preparing secure device session…") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        runCatching { api.ensureDevice() }
            .onSuccess { status = "Ready to connect" }
            .onFailure { status = it.message ?: "Could not connect to server" }
    }

    LaunchedEffect(generatedCode, tab) {
        val activeCode = generatedCode
        if (tab == 0 && activeCode != null) {
            while (true) {
                runCatching { api.pairingStatus(activeCode) }
                    .onSuccess { result ->
                        if (result.status == "paired" && result.conversationId != null) {
                            onPaired(result.conversationId)
                            return@LaunchedEffect
                        }
                        status = if (result.status == "expired") "Code expired. Create a new one." else "Waiting for the other device…"
                    }
                    .onFailure { status = it.message ?: "Connection interrupted" }
                delay(2500)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Canvas)) {
        Box(Modifier.fillMaxWidth().height(245.dp).background(Brush.linearGradient(listOf(Color(0xFF171B39), Color(0xFF34316B), Color(0xFF7568E9)))), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.WifiTethering, null, tint = Cyan, modifier = Modifier.size(54.dp))
                Spacer(Modifier.height(15.dp))
                Text("nexa", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.ExtraBold)
                Text("YOUR SPACE. YOUR PEOPLE.", color = Color.White.copy(.65f), fontSize = 9.sp, letterSpacing = 2.sp)
                Spacer(Modifier.height(14.dp))
                Text("Private connection, made simple", color = Color.White, fontSize = 13.sp)
            }
        }
        Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp)).background(Color(0xFFECEEF6)).padding(5.dp)) {
                listOf("Create a link", "Enter a code").forEachIndexed { index, label ->
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (tab == index) Color.White else Color.Transparent).clickable { tab = index; status = "Ready to connect" }.padding(13.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = if (tab == index) Ink else Muted, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            if (tab == 0) {
                Text("Connect another device", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Share this one-time code with your other device.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(24.dp))
                Text(generatedCode?.chunked(3)?.joinToString(" ") ?: "------", color = Violet, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 5.sp)
                Text(if (generatedCode == null) "CREATE A REAL SERVER CODE" else "EXPIRES IN FIVE MINUTES", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.padding(top = 9.dp))
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        generatedCode?.let { value ->
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Nexa pairing code", value))
                            status = "Code copied"
                        }
                    }, enabled = generatedCode != null) { Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(6.dp)); Text("Copy code") }
                    Button(enabled = !busy, onClick = {
                        scope.launch {
                            busy = true
                            runCatching { api.createPairingCode().getString("code") }
                                .onSuccess { generatedCode = it; status = "Waiting for the other device…" }
                                .onFailure { status = it.message ?: "Could not create code" }
                            busy = false
                        }
                    }) { Text(if (busy) "Please wait…" else if (generatedCode == null) "Create code" else "New code") }
                }
            } else {
                Text("Enter their code", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Enter the six-digit code shown on the other device.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(24.dp))
                BasicTextField(code, { code = it.filter(Char::isDigit).take(6) }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(18.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, textStyle = TextStyle(color = Violet, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 8.sp, textAlign = TextAlign.Center), decorationBox = { inner -> Box(contentAlignment = Alignment.Center) { if (code.isEmpty()) Text("•••  •••", color = Muted); inner() } })
                Spacer(Modifier.height(16.dp))
                Button(enabled = code.length == 6 && !busy, onClick = {
                    scope.launch {
                        busy = true
                        runCatching { api.claimCode(code) }
                            .onSuccess(onPaired)
                            .onFailure { status = it.message ?: "Could not pair devices" }
                        busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Connecting…" else "Connect securely") }
            }
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = Color(0xFF24A99F), modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(7.dp))
                Text(status, color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatScreen(api: NexaApi, conversationId: String, onBack: () -> Unit) {
    var draft by remember { mutableStateOf("") }
    var messages by remember { mutableStateOf<List<NexaMessage>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val ownDeviceId = remember { context.getSharedPreferences("nexa_session", Context.MODE_PRIVATE).getString("device_id", null) }
    var transferStatus by remember { mutableStateOf<String?>(null) }
    var pendingDownload by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var peerStatus by remember { mutableStateOf<NexaPeerStatus?>(null) }
    var selectedMessage by remember { mutableStateOf<NexaMessage?>(null) }
    var editingMessage by remember { mutableStateOf<NexaMessage?>(null) }
    var editText by remember { mutableStateOf("") }
    val notifiedMessages = remember { mutableSetOf<String>() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var appVisible by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> appVisible = event == Lifecycle.Event.ON_RESUME }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pending = pendingDownload
        if (uri != null && pending != null) runCatching {
            context.contentResolver.openOutputStream(uri)?.use { it.write(pending.second) }
        }.onSuccess { transferStatus = "File saved" }.onFailure { transferStatus = it.message ?: "Could not save file" }
        pendingDownload = null
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            sending = true
            transferStatus = "Preparing attachment…"
            runCatching {
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else "attachment"
                } ?: "attachment"
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read selected file")
                api.uploadAttachment(conversationId, name, mime, bytes)
            }.onSuccess { transferStatus = "Attachment sent" }
                .onFailure { transferStatus = it.message ?: "Upload failed" }
            sending = false
        }
    }

    LaunchedEffect(conversationId) {
        while (true) {
            runCatching {
                val incoming = api.getMessages(conversationId, 0L, "")
                val peer = api.getPeerStatus(conversationId)
                incoming to peer
            }.onSuccess { (incoming, peer) ->
                val previousIds = messages.map { it.id }.toSet()
                val newIncoming = incoming.filter { it.senderDeviceId != ownDeviceId && it.id !in previousIds && it.deletedAt == null }
                messages = incoming
                if (!appVisible) {
                    newIncoming.forEach { item ->
                        if (notifiedMessages.add(item.id)) {
                            val notification = Notification.Builder(context, "nexa_messages")
                                .setSmallIcon(android.R.drawable.ic_dialog_info)
                                .setContentTitle("New message on Nexa")
                                .setContentText(item.body.ifBlank { item.attachmentName ?: "New attachment" })
                                .setAutoCancel(true)
                                .build()
                            context.getSystemService(NotificationManager::class.java).notify(item.id.hashCode(), notification)
                        }
                    }
                }
                peerStatus = peer
                if (incoming.any { it.senderDeviceId != ownDeviceId && it.readAt == null && it.deletedAt == null }) runCatching { api.markRead(conversationId) }
                error = null
            }.onFailure { error = it.message ?: "Unable to refresh messages" }
            delay(1500)
        }
    }

    Column(Modifier.fillMaxSize().background(Canvas)) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ArrowBack, "Back", Modifier.clickable(onClick = onBack), tint = Ink)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(peerStatus?.name ?: "Nexa chat", color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(error ?: if (peerStatus?.online == true) "Online" else if ((peerStatus?.lastSeenAt ?: 0L) > 0) "Last seen " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(peerStatus!!.lastSeenAt)) else "Offline", color = if (error == null && peerStatus?.online == true) Color(0xFF299D83) else if (error != null) Color(0xFFCB5656) else Muted, fontSize = 10.sp)
            }
            Icon(Icons.Rounded.Lock, null, tint = Violet)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 15.dp), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 18.dp)) {
            items(messages, key = { it.id }) { item ->
                val mine = ownDeviceId != null && item.senderDeviceId == ownDeviceId
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                    Column(Modifier.widthIn(max = 290.dp).clip(RoundedCornerShape(17.dp)).background(if (mine) Violet else Color.White)
                        .combinedClickable(onClick = {}, onLongClick = { if (mine && item.deletedAt == null) selectedMessage = item })
                        .padding(horizontal = 15.dp, vertical = 11.dp)) {
                        if (item.deletedAt != null) {
                            Text("This message was deleted", color = if (mine) Color.White.copy(.75f) else Muted, fontSize = 13.sp)
                        } else if (item.attachmentId != null && item.attachmentName != null) {
                            Text("📎 ${item.attachmentName}", color = if (mine) Color.White else Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = {
                                scope.launch {
                                    transferStatus = "Downloading…"
                                    runCatching { api.downloadAttachment(item) }
                                        .onSuccess { bytes -> pendingDownload = (item.attachmentName ?: "attachment") to bytes; saveFile.launch(item.attachmentName ?: "attachment") }
                                        .onFailure { transferStatus = it.message ?: "Download failed" }
                                }
                            }) { Text("Download", color = if (mine) Color.White else Violet) }
                        } else Text(item.body, color = if (mine) Color.White else Ink, fontSize = 14.sp)
                        if (mine && item.deletedAt == null) {
                            val receipt = when { item.readAt != null -> "✓✓"; item.deliveredAt != null -> "✓✓"; else -> "✓" }
                            Text(receipt + if (item.editedAt != null) " · Edited" else "", color = if (item.readAt != null) Cyan else if (mine) Color.White.copy(.72f) else Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.End))
                        }
                    }
                }
            }
        }
        if (transferStatus != null) Text(transferStatus!!, color = Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 14.dp, vertical = 4.dp))
        Row(Modifier.fillMaxWidth().background(Color.White).padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Add, "Attach file", tint = Violet, modifier = Modifier.clip(CircleShape).clickable(enabled = !sending) { pickFile.launch(arrayOf("*/*")) }.padding(9.dp))
            BasicTextField(draft, { draft = it }, Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(Color(0xFFF1F2F8)).padding(horizontal = 16.dp, vertical = 13.dp), textStyle = TextStyle(color = Ink, fontSize = 14.sp), decorationBox = { inner -> Box { if (draft.isEmpty()) Text("Write a message…", color = Muted, fontSize = 13.sp); inner() } })
            Spacer(Modifier.width(9.dp))
            Icon(Icons.Rounded.Send, "Send", tint = Color.White, modifier = Modifier.clip(CircleShape).background(Violet).clickable(enabled = draft.isNotBlank() && !sending) {
                val text = draft.trim()
                draft = ""
                scope.launch {
                    sending = true
                    runCatching { api.sendMessage(conversationId, text) }
                        .onSuccess { sent -> messages = (messages + sent).distinctBy { it.id }.sortedBy { it.createdAt }; error = null }
                        .onFailure { error = it.message ?: "Message could not be sent"; draft = text }
                    sending = false
                }
            }.padding(12.dp))
        }
    }
    selectedMessage?.let { message ->
        AlertDialog(onDismissRequest = { selectedMessage = null },
            title = { Text("Message options") },
            text = { Text("Edit or delete this message for both devices.") },
            confirmButton = {
                Column {
                    TextButton(onClick = { editingMessage = message; editText = message.body; selectedMessage = null }) { Text("Edit message") }
                    TextButton(onClick = { scope.launch { runCatching { api.deleteMessage(conversationId, message.id) }.onFailure { error = it.message }; selectedMessage = null } }) { Text("Delete for everyone", color = Color.Red) }
                }
            },
            dismissButton = { TextButton(onClick = { selectedMessage = null }) { Text("Cancel") } })
    }
    editingMessage?.let { message ->
        AlertDialog(onDismissRequest = { editingMessage = null },
            title = { Text("Edit message") },
            text = { OutlinedTextField(editText, { editText = it }, label = { Text("Message") }) },
            confirmButton = { TextButton(onClick = { scope.launch { runCatching { api.editMessage(conversationId, message.id, editText) }.onFailure { error = it.message }; editingMessage = null } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editingMessage = null }) { Text("Cancel") } })
    }

}
