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
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Search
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
private val Gold = Color(0xFFC08A2E)
private val Canvas = Color(0xFFF7F8FC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel("nexa_messages", "Nexa messages", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        // Nexa is a full chat app (text, photos, voice and video), so we ask
        // for every permission it needs up front, the first time it opens.
        val needed = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= 33) {
            needed += Manifest.permission.POST_NOTIFICATIONS
            needed += Manifest.permission.READ_MEDIA_IMAGES
            needed += Manifest.permission.READ_MEDIA_VIDEO
        } else {
            needed += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val missing = needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1201)
        setContent { NexaApp() }
    }
}

@Composable
private fun NexaApp() {
    val context = LocalContext.current
    val api = remember { NexaApi(context) }
    val prefs = remember { context.getSharedPreferences("nexa_session", Context.MODE_PRIVATE) }
    var conversationId by remember { mutableStateOf(prefs.getString("conversation_id", null)) }
    var me by remember { mutableStateOf<NexaMe?>(null) }
    var screen by remember { mutableStateOf("loading") }

    LaunchedEffect(Unit) {
        runCatching { api.me() }
            .onSuccess { result ->
                me = result
                screen = if (result.username == null) "username" else if (conversationId != null) "chat" else "devices"
            }
            .onFailure { screen = "username" }
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = Violet, background = Canvas, surface = Color.White)) {
        Surface(Modifier.fillMaxSize(), color = Canvas) {
            AnimatedContent(screen, label = "screen", transitionSpec = { fadeIn() togetherWith fadeOut() }) { target ->
                when (target) {
                    "loading" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Violet) }
                    "username" -> UsernameSetupScreen(api, onDone = { result -> me = result; screen = "devices" })
                    "chat" -> conversationId?.let { ChatScreen(api, it, onBack = { screen = "devices" }) }
                    "friends" -> FriendsScreen(api, onBack = { screen = "devices" }, onStarted = { id ->
                        prefs.edit().putString("conversation_id", id).apply(); conversationId = id; screen = "chat"
                    })
                    "admin" -> AdminScreen(api, onBack = { screen = "devices" })
                    else -> DeviceListScreen(api, me,
                        onAdd = { screen = "friends" },
                        onAdmin = { screen = "admin" },
                        onOpen = { id -> conversationId = id; prefs.edit().putString("conversation_id", id).apply(); screen = "chat" },
                        onSignOut = { api.signOut(); conversationId = null; me = null; screen = "username" })
                }
            }
        }
    }
}

@Composable
private fun UsernameSetupScreen(api: NexaApi, onDone: (NexaMe) -> Unit) {
    var name by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var available by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val format = Regex("^[\\p{L}\\p{N}_]{3,24}$")

    LaunchedEffect(name) {
        available = false
        if (name.isEmpty()) { status = null; return@LaunchedEffect }
        if (!format.matches(name)) { status = "من 3 إلى 24 حرفًا: حروف وأرقام و_ فقط."; return@LaunchedEffect }
        delay(350)
        status = "جاري التحقق…"
        runCatching { api.checkUsernameAvailable(name) }
            .onSuccess { ok -> available = ok; status = if (ok) "الاسم متاح ✓" else "هذا الاسم مستخدم بالفعل." }
            .onFailure { status = it.message }
    }

    Column(Modifier.fillMaxSize().background(Canvas).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(58.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFFE9E8FF)), contentAlignment = Alignment.Center) {
            Text("✦", color = Violet, fontSize = 26.sp)
        }
        Spacer(Modifier.height(16.dp))
        Text("اختر اسم المستخدم الخاص بك", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("هذا هو الاسم الذي سيبحث به أصدقاؤك عنك، ومينفعش يتكرر.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(22.dp))
        OutlinedTextField(name, { name = it.trim() }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("اسم المستخدم") })
        status?.let { Text(it, color = if (available) Color(0xFF249E7C) else Color(0xFFCB5656), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(16.dp))
        Button(enabled = available && !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            scope.launch {
                busy = true
                runCatching { api.setUsername(name) }
                    .onSuccess(onDone)
                    .onFailure { status = it.message }
                busy = false
            }
        }) { Text(if (busy) "جاري الحفظ…" else "بدء استخدام Nexa") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceListScreen(api: NexaApi, me: NexaMe?, onAdd: () -> Unit, onAdmin: () -> Unit, onOpen: (String) -> Unit, onSignOut: () -> Unit) {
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
                Text("@${me?.username ?: ""}", color = Muted, fontSize = 12.sp)
            }
            if (me?.isAdmin == true) {
                IconButton(onClick = onAdmin) { Icon(Icons.Rounded.AdminPanelSettings, "لوحة التحكم", tint = Gold) }
            }
            TextButton(onClick = onSignOut) { Text("تسجيل خروج", color = Muted) }
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(8.dp)); Text("إضافة أصدقاء") }
        Spacer(Modifier.height(16.dp))
        if (devices.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.WifiTethering, null, tint = Violet, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("لسه معندكش أي أصدقاء", color = Ink, fontWeight = FontWeight.Bold)
                    Text("اضغط «إضافة أصدقاء» وابحث باسم المستخدم.", color = Muted, fontSize = 12.sp)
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
                            Text(if (device.online) "متصل الآن" else if (device.lastSeenAt > 0) "آخر ظهور " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(device.lastSeenAt)) else "غير متصل", color = if (device.online) Color(0xFF249E7C) else Muted, fontSize = 11.sp)
                        }
                        Text("‹", color = Violet, fontSize = 25.sp)
                    }
                }
            }
        }
        feedback?.let { Text(it, color = Color(0xFFB94D4D), fontSize = 11.sp) }
    }
    selected?.let { device ->
        AlertDialog(onDismissRequest = { selected = null }, title = { Text(device.peerName) },
            text = { Text("إدارة هذا الصديق.") },
            confirmButton = {
                Column {
                    TextButton(onClick = { renameTarget = device; renameText = device.peerName; selected = null }) { Text("تغيير اسم العرض") }
                    TextButton(onClick = { scope.launch { runCatching { api.clearChat(device.conversationId) }.onSuccess { feedback = "تم حذف سجل المحادثة" }.onFailure { feedback = it.message }; selected = null } }) { Text("حذف سجل المحادثة") }
                    TextButton(onClick = { scope.launch { runCatching { api.removePairedDevice(device.conversationId) }.onSuccess { devices = devices.filterNot { it.conversationId == device.conversationId }; feedback = "تمت إزالة الصديق" }.onFailure { feedback = it.message }; selected = null } }) { Text("إزالة الصديق", color = Color.Red) }
                }
            },
            dismissButton = { TextButton(onClick = { selected = null }) { Text("إلغاء") } })
    }
    renameTarget?.let { device ->
        AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text("تغيير اسم العرض") },
            text = { OutlinedTextField(renameText, { renameText = it }, label = { Text("الاسم") }, singleLine = true) },
            confirmButton = { TextButton(onClick = { scope.launch { runCatching { api.renameChatDevice(device.conversationId, renameText) }.onSuccess { feedback = "تم تحديث الاسم" }.onFailure { feedback = it.message }; renameTarget = null } }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("إلغاء") } })
    }
}

@Composable
private fun FriendsScreen(api: NexaApi, onBack: () -> Unit, onStarted: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<NexaUserResult>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(query) {
        if (query.trim().length < 1) { results = emptyList(); return@LaunchedEffect }
        delay(300)
        runCatching { api.searchUsers(query.trim()) }
            .onSuccess { results = it; error = null }
            .onFailure { error = it.message }
    }

    Column(Modifier.fillMaxSize().background(Canvas)) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ArrowBack, "رجوع", Modifier.clickable(onClick = onBack), tint = Ink)
            Spacer(Modifier.width(14.dp))
            Text("إضافة أصدقاء", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        Column(Modifier.padding(20.dp)) {
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, label = { Text("ابحث باسم المستخدم") })
            Spacer(Modifier.height(14.dp))
            error?.let { Text(it, color = Color(0xFFB94D4D), fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp)) }
            if (query.isNotBlank() && results.isEmpty() && error == null) Text("لا يوجد أحد بهذا الاسم.", color = Muted, fontSize = 12.sp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(results, key = { it.deviceId }) { user ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFE9E8FF)), contentAlignment = Alignment.Center) {
                            Text(user.username.take(1).uppercase(), color = Violet, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(user.username, color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(if (user.online) "متصل الآن" else "غير متصل", color = if (user.online) Color(0xFF249E7C) else Muted, fontSize = 11.sp)
                        }
                        Button(enabled = !busy, onClick = {
                            scope.launch {
                                busy = true
                                runCatching { api.startConversation(user.username) }
                                    .onSuccess(onStarted)
                                    .onFailure { error = it.message }
                                busy = false
                            }
                        }) { Text("مراسلة") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminScreen(api: NexaApi, onBack: () -> Unit) {
    var users by remember { mutableStateOf<List<NexaAdminUser>>(emptyList()) }
    var filter by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmTarget by remember { mutableStateOf<NexaAdminUser?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun reload() {
        runCatching { api.adminListUsers() }.onSuccess { users = it; error = null }.onFailure { error = it.message }
    }
    LaunchedEffect(Unit) { reload() }

    Column(Modifier.fillMaxSize().background(Canvas)) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ArrowBack, "رجوع", Modifier.clickable(onClick = onBack), tint = Ink)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("لوحة التحكم", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("كل المستخدمين", color = Muted, fontSize = 11.sp)
            }
            Icon(Icons.Rounded.AdminPanelSettings, null, tint = Gold)
        }
        Column(Modifier.padding(20.dp)) {
            OutlinedTextField(filter, { filter = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("فلترة بالاسم") })
            Spacer(Modifier.height(10.dp))
            Text("هذه اللوحة تعرض الأسماء وحالة الاتصال فقط لإدارة الحسابات، ولا تتيح الوصول لكاميرا أو ميكروفون أو موقع أي مستخدم آخر بأي شكل.",
                color = Muted, fontSize = 10.sp, modifier = Modifier.padding(bottom = 12.dp))
            error?.let { Text(it, color = Color(0xFFB94D4D), fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp)) }
            val visible = users.filter { filter.isBlank() || (it.username ?: "").contains(filter, ignoreCase = true) }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(visible, key = { it.deviceId }) { user ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFFE9E8FF)), contentAlignment = Alignment.Center) {
                            Text((user.username ?: "?").take(1).uppercase(), color = Violet, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(user.username ?: "(بدون اسم)", color = Ink, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text((if (user.online) "متصل الآن" else "غير متصل") + " · انضم في " + java.text.DateFormat.getDateInstance().format(java.util.Date(user.createdAt)), color = Muted, fontSize = 10.sp)
                        }
                        TextButton(onClick = { confirmTarget = user }) { Text("حظر", color = Color.Red) }
                    }
                }
            }
        }
    }
    confirmTarget?.let { target ->
        AlertDialog(onDismissRequest = { confirmTarget = null }, title = { Text("حظر ${target.username ?: "المستخدم"}؟") },
            text = { Text("سيُحرَّر اسمه ولن يستطيع الدخول بحسابه الحالي بعد الآن.") },
            confirmButton = { TextButton(onClick = { scope.launch { runCatching { api.adminBanUser(target.deviceId) }.onSuccess { reload() }.onFailure { error = it.message }; confirmTarget = null } }) { Text("حظر", color = Color.Red) } },
            dismissButton = { TextButton(onClick = { confirmTarget = null }) { Text("إلغاء") } })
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
        }.onSuccess { transferStatus = "تم حفظ الملف" }.onFailure { transferStatus = it.message ?: "تعذر حفظ الملف" }
        pendingDownload = null
    }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            sending = true
            transferStatus = "جاري تجهيز المرفق…"
            runCatching {
                val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else "attachment"
                } ?: "attachment"
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read selected file")
                api.uploadAttachment(conversationId, name, mime, bytes)
            }.onSuccess { transferStatus = "تم إرسال المرفق" }
                .onFailure { transferStatus = it.message ?: "فشل الرفع" }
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
                                .setContentTitle("رسالة جديدة على Nexa")
                                .setContentText(item.body.ifBlank { item.attachmentName ?: "مرفق جديد" })
                                .setAutoCancel(true)
                                .build()
                            context.getSystemService(NotificationManager::class.java).notify(item.id.hashCode(), notification)
                        }
                    }
                }
                peerStatus = peer
                if (incoming.any { it.senderDeviceId != ownDeviceId && it.readAt == null && it.deletedAt == null }) runCatching { api.markRead(conversationId) }
                error = null
            }.onFailure { error = it.message ?: "تعذر تحديث الرسائل" }
            delay(1500)
        }
    }

    Column(Modifier.fillMaxSize().background(Canvas)) {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ArrowBack, "رجوع", Modifier.clickable(onClick = onBack), tint = Ink)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(peerStatus?.name ?: "محادثة Nexa", color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(error ?: if (peerStatus?.online == true) "متصل الآن" else if ((peerStatus?.lastSeenAt ?: 0L) > 0) "آخر ظهور " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(peerStatus!!.lastSeenAt)) else "غير متصل", color = if (error == null && peerStatus?.online == true) Color(0xFF299D83) else if (error != null) Color(0xFFCB5656) else Muted, fontSize = 10.sp)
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
                            Text("تم حذف هذه الرسالة", color = if (mine) Color.White.copy(.75f) else Muted, fontSize = 13.sp)
                        } else if (item.attachmentId != null && item.attachmentName != null) {
                            Text("📎 ${item.attachmentName}", color = if (mine) Color.White else Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = {
                                scope.launch {
                                    transferStatus = "جاري التحميل…"
                                    runCatching { api.downloadAttachment(item) }
                                        .onSuccess { bytes -> pendingDownload = (item.attachmentName ?: "attachment") to bytes; saveFile.launch(item.attachmentName ?: "attachment") }
                                        .onFailure { transferStatus = it.message ?: "فشل التحميل" }
                                }
                            }) { Text("تحميل", color = if (mine) Color.White else Violet) }
                        } else Text(item.body, color = if (mine) Color.White else Ink, fontSize = 14.sp)
                        if (mine && item.deletedAt == null) {
                            val receipt = when { item.readAt != null -> "✓✓"; item.deliveredAt != null -> "✓✓"; else -> "✓" }
                            Text(receipt + if (item.editedAt != null) " · معدَّلة" else "", color = if (item.readAt != null) Cyan else if (mine) Color.White.copy(.72f) else Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.End))
                        }
                    }
                }
            }
        }
        if (transferStatus != null) Text(transferStatus!!, color = Muted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 14.dp, vertical = 4.dp))
        Row(Modifier.fillMaxWidth().background(Color.White).padding(11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Add, "إرفاق ملف", tint = Violet, modifier = Modifier.clip(CircleShape).clickable(enabled = !sending) { pickFile.launch(arrayOf("*/*")) }.padding(9.dp))
            BasicTextField(draft, { draft = it }, Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(Color(0xFFF1F2F8)).padding(horizontal = 16.dp, vertical = 13.dp), textStyle = TextStyle(color = Ink, fontSize = 14.sp), decorationBox = { inner -> Box { if (draft.isEmpty()) Text("اكتب رسالة…", color = Muted, fontSize = 13.sp); inner() } })
            Spacer(Modifier.width(9.dp))
            Icon(Icons.Rounded.Send, "إرسال", tint = Color.White, modifier = Modifier.clip(CircleShape).background(Violet).clickable(enabled = draft.isNotBlank() && !sending) {
                val text = draft.trim()
                draft = ""
                scope.launch {
                    sending = true
                    runCatching { api.sendMessage(conversationId, text) }
                        .onSuccess { sent -> messages = (messages + sent).distinctBy { it.id }.sortedBy { it.createdAt }; error = null }
                        .onFailure { error = it.message ?: "تعذر إرسال الرسالة"; draft = text }
                    sending = false
                }
            }.padding(12.dp))
        }
    }
    selectedMessage?.let { message ->
        AlertDialog(onDismissRequest = { selectedMessage = null },
            title = { Text("خيارات الرسالة") },
            text = { Text("تعديل أو حذف هذه الرسالة لدى الطرفين.") },
            confirmButton = {
                Column {
                    TextButton(onClick = { editingMessage = message; editText = message.body; selectedMessage = null }) { Text("تعديل الرسالة") }
                    TextButton(onClick = { scope.launch { runCatching { api.deleteMessage(conversationId, message.id) }.onFailure { error = it.message }; selectedMessage = null } }) { Text("حذف للجميع", color = Color.Red) }
                }
            },
            dismissButton = { TextButton(onClick = { selectedMessage = null }) { Text("إلغاء") } })
    }
    editingMessage?.let { message ->
        AlertDialog(onDismissRequest = { editingMessage = null },
            title = { Text("تعديل الرسالة") },
            text = { OutlinedTextField(editText, { editText = it }, label = { Text("الرسالة") }) },
            confirmButton = { TextButton(onClick = { scope.launch { runCatching { api.editMessage(conversationId, message.id, editText) }.onFailure { error = it.message }; editingMessage = null } }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { editingMessage = null }) { Text("إلغاء") } })
    }

}
