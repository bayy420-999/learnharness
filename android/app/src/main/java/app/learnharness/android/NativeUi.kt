package app.learnharness.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// LearnHarness dark palette (matches web UI screenshots)
// Exact Muse night tokens (MUSE-APP-UI-REFERENCE.md deep extraction)
private val Bg = Color(0xFF121214)
private val Surface = Color(0xFF232327)
private val Surface2 = Color(0xFF343638) // card night
private val Ink = Color(0xFFF5F5F5)
private val Muted = Color(0xFF9C9A94)
private val Accent = Color(0xFF5AA8FF) // dark accent (light #0064D4)
private val Bubble = Color(0xFF2E3A4A) // user: tinted (Muse pale-blue role, dark)
private val AssistantBubble = Color(0xFF232327) // assistant: gray (Muse #E9EAEB role, dark)

@Composable
fun LhTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Bg, surface = Surface, onBackground = Ink,
            onSurface = Ink, primary = Accent, onPrimary = Color.Black,
            surfaceVariant = Surface2, onSurfaceVariant = Muted,
        ),
        content = content,
    )
}

enum class Screen { CHAT, WEB }

/** Mic glyph (not in material-icons-core; avoids the extended artifact). */
private val MicIcon: ImageVector = ImageVector.Builder(
    name = "Mic", defaultWidth = 24.dp, defaultHeight = 24.dp,
    viewportWidth = 24f, viewportHeight = 24f,
).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(12f, 14f)
        curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
        verticalLineTo(5f)
        curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
        curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
        verticalLineTo(11f)
        curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
        close()
        moveTo(17.91f, 11f)
        horizontalLineTo(19.91f)
        curveTo(19.91f, 15.08f, 16.73f, 18.44f, 12.73f, 18.87f)
        verticalLineTo(22f)
        horizontalLineTo(11.27f)
        verticalLineTo(18.87f)
        curveTo(7.27f, 18.44f, 4.09f, 15.08f, 4.09f, 11f)
        horizontalLineTo(6.09f)
        curveTo(6.09f, 14.26f, 8.74f, 16.91f, 12f, 16.91f)
        curveTo(15.26f, 16.91f, 17.91f, 14.26f, 17.91f, 11f)
        close()
    }
}.build()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NativeApp(onShareLogs: () -> Unit, onExit: () -> Unit, webFallback: @Composable (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Starting…") }
    var sessions by remember { mutableStateOf<List<Session>>(emptyList()) }
    var current by remember { mutableStateOf<Session?>(null) }
    var messages by remember { mutableStateOf<List<Msg>>(emptyList()) }
    var streaming by remember { mutableStateOf<Msg?>(null) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var screen by remember { mutableStateOf(Screen.CHAT) }
    var webPath by remember { mutableStateOf("/") }
    var showModels by remember { mutableStateOf(false) }
    var showProviders by remember { mutableStateOf(false) }
    var modelLabel by remember { mutableStateOf<String?>(null) }
    val drawer = rememberDrawerState(DrawerValue.Closed)

    suspend fun refreshSessions() {
        runCatching { withContext(Dispatchers.IO) { parseSessions(Api.get("/api/chats")) } }
            .onSuccess { sessions = it }
            .onFailure { AppLog.log("sessions fail ${it.message}") }
    }

    suspend fun openSession(s: Session) {
        current = s; streaming = null; error = null; screen = Screen.CHAT
        modelLabel = s.modelId
        runCatching {
            withContext(Dispatchers.IO) { parseHistory(Api.get("/api/chats/${s.id}")) }
        }.onSuccess { messages = it }
            .onFailure { error = "Couldn't load session: ${it.message}" }
    }

    // Poll server state; load sessions once READY (splash -> native, no WebView)
    LaunchedEffect(Unit) {
        while (true) {
            status = ServerState.message.ifEmpty { "Starting…" }
            if (ServerState.phase == ServerState.Phase.READY && ServerState.port > 0) {
                if (!ready) {
                    ready = true
                    refreshSessions()
                    sessions.firstOrNull()?.let { openSession(it) }
                }
                break
            }
            if (ServerState.phase == ServerState.Phase.ERROR) break
            delay(400)
        }
    }

    fun send(text: String) {
        val chat = current ?: return
        if (sending || text.isBlank()) return
        sending = true; error = null
        messages = messages + Msg("user", text)
        scope.launch {
            var attempts = 0
            while (true) {
                val code = withContext(Dispatchers.IO) {
                    Api.streamChat(chat.id, text) { ev ->
                        when (ev.optString("type")) {
                            "message_update", "message_start", "message_end" -> {
                                val m = ev.optJSONObject("message")
                                if (m != null && m.optString("role") == "assistant") {
                                    parseMessage(m)?.let { streaming = it }
                                }
                            }
                            "error" -> error = ev.optString("errorText", "Turn failed")
                        }
                    }
                }
                if (code == 409 && attempts++ < 30) { delay(2000); continue }
                if (code != 200) error = "Send failed (HTTP $code)" +
                    if (code == 503) " — set up a provider/model first (drawer → Providers)." else ""
                break
            }
            streaming?.let { messages = messages + it }
            streaming = null; sending = false
            // Reconcile with server record (tool results, titles, coverage)
            openSession(chat); refreshSessions()
        }
    }

    if (!ready) {
        Box(Modifier.fillMaxSize().background(Bg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("LearnHarness", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(16.dp))
                if (ServerState.phase == ServerState.Phase.ERROR) {
                    Text(status, color = Color(0xFFFF8A80), modifier = Modifier.padding(24.dp))
                } else {
                    CircularProgressIndicator(color = Accent)
                    Spacer(Modifier.height(12.dp))
                    Text(status, color = Muted)
                }
                Spacer(Modifier.height(24.dp))
                Row {
                    TextButton(onClick = onShareLogs) { Text("Share logs", color = Muted) }
                    TextButton(onClick = onExit) { Text("Exit", color = Muted) }
                }
            }
        }
        return
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Surface, modifier = Modifier.width(320.dp)) {
                DrawerContent(
                    sessions = sessions,
                    currentId = current?.id,
                    onPick = { scope.launch { drawer.close() }; scope.launch { openSession(it) } },
                    onNew = { kind ->
                        scope.launch {
                            drawer.close()
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    Api.send("/api/chats", "POST",
                                        JSONObject().put("title", "").put("kind", kind)).second
                                }
                            }.onSuccess { refreshSessions()
                                sessions.firstOrNull { s -> s.id == it.optString("id") }
                                    ?.let { s -> openSession(s) }
                            }.onFailure { error = "New session failed: ${it.message}" }
                        }
                    },
                    onProviders = { scope.launch { drawer.close() }; showProviders = true },
                    onWeb = { path ->
                        scope.launch { drawer.close() }; webPath = path; screen = Screen.WEB
                    },
                )
            }
        },
    ) {
        Scaffold(
            containerColor = Bg,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawer.open() } }) {
                            Icon(Icons.Filled.Menu, "Sessions", tint = Ink)
                        }
                    },
                    title = {
                        Text(
                            if (screen == Screen.WEB) "LearnHarness (web)"
                            else current?.title ?: "LearnHarness",
                            color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        )
                    },
                    actions = {
                        if (screen == Screen.WEB) {
                            TextButton(onClick = { screen = Screen.CHAT }) {
                                Text("Native", color = Accent)
                            }
                        }
                        var menu by remember { mutableStateOf(false) }
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Filled.MoreVert, "More", tint = Ink)
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Providers / API keys") },
                                onClick = { menu = false; showProviders = true })
                            DropdownMenuItem(text = { Text("Graph (web)") },
                                onClick = { menu = false; webPath = "/"; screen = Screen.WEB })
                            DropdownMenuItem(text = { Text("Settings (web)") },
                                onClick = { menu = false; webPath = "/"; screen = Screen.WEB })
                            DropdownMenuItem(text = { Text("Share logs") },
                                onClick = { menu = false; onShareLogs() })
                            DropdownMenuItem(text = { Text("Exit") },
                                onClick = { menu = false; onExit() })
                        }
                    },
                )
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                if (screen == Screen.WEB) {
                    webFallback(webPath)
                } else {
                    Column(Modifier.fillMaxSize()) {
                        ChatStream(
                            messages = messages, streaming = streaming,
                            sending = sending, modifier = Modifier.weight(1f),
                        )
                        error?.let {
                            Text(it, color = Color(0xFFFF8A80),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                fontSize = 13.sp)
                        }
                        Composer(
                            enabled = current != null && !sending,
                            modelLabel = modelLabel,
                            onModel = { showModels = true },
                            onSend = { send(it) },
                        )
                    }
                }
            }
        }
    }

    if (showModels) {
        ModelSheet(
            onDismiss = { showModels = false },
            onPick = { provider, id ->
                showModels = false; modelLabel = id
                val chat = current
                if (chat != null) scope.launch {
                    withContext(Dispatchers.IO) {
                        Api.send("/api/chats/${chat.id}/settings", "PUT",
                            JSONObject().put("model",
                                JSONObject().put("provider", provider).put("id", id)))
                    }
                }
            },
        )
    }
    if (showProviders) ProviderSheet(onDismiss = { showProviders = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrawerContent(
    sessions: List<Session>, currentId: String?,
    onPick: (Session) -> Unit, onNew: (String) -> Unit,
    onProviders: () -> Unit, onWeb: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("teach") }
    Column(Modifier.fillMaxHeight().padding(12.dp)) {
        Text("LearnHarness", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(8.dp))
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("Search sessions", color = Muted) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = Muted) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            listOf("teach" to "TEACH", "practice" to "PRACTICE").forEach { (k, label) ->
                FilterChip(
                    selected = kind == k, onClick = { kind = k },
                    label = { Text(label, fontSize = 12.sp) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { onNew(kind) }, shape = RoundedCornerShape(24.dp)) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Text("New")
            }
        }
        Spacer(Modifier.height(8.dp))
        val filtered = sessions.filter {
            query.isBlank() || it.title.contains(query, ignoreCase = true)
        }
        LazyColumn(Modifier.weight(1f)) {
            items(filtered, key = { it.id }) { s ->
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (s.id == currentId) Surface2 else Color.Transparent)
                        .clickable { onPick(s) }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.title, color = Ink, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, fontSize = 15.sp)
                        Text(
                            buildString {
                                append(s.kind)
                                if (s.pendingQuestion) append(" · question waiting")
                                if (s.busy) append(" · running")
                            },
                            color = Muted, fontSize = 12.sp,
                        )
                    }
                    if (s.busy) CircularProgressIndicator(
                        Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                }
            }
        }
        HorizontalDivider(color = Surface2)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onProviders) {
                Icon(Icons.Filled.Lock, null, tint = Muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text("Providers", color = Muted)
            }
            TextButton(onClick = { onWeb("/") }) {
                Icon(Icons.Filled.Settings, null, tint = Muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text("Settings", color = Muted)
            }
        }
    }
}

@Composable
private fun ChatStream(messages: List<Msg>, streaming: Msg?, sending: Boolean, modifier: Modifier) {
    val state = rememberLazyListState()
    val all = if (streaming != null) messages + streaming else messages
    LaunchedEffect(all.size, streaming?.text?.length) {
        if (all.isNotEmpty()) state.animateScrollToItem(all.size - 1)
    }
    if (all.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("What do you want to learn?", color = Muted, fontSize = 18.sp)
        }
        return
    }
    LazyColumn(
        state = state, modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(all) { m -> MessageRow(m) }
        if (sending && streaming == null) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp)); Text("Thinking…", color = Muted)
            }
        }
    }
}

@Composable
private fun MessageRow(m: Msg) {
    if (m.role == "user") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Box(
                Modifier.fillMaxWidth(0.85f)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Bubble).padding(horizontal = 14.dp, vertical = 10.dp),
            ) { Text(m.text, color = Ink, fontSize = 15.sp, lineHeight = 21.sp) }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
    Column(
        Modifier.fillMaxWidth(0.92f).clip(RoundedCornerShape(20.dp))
            .background(AssistantBubble).padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        if (m.thinking.isNotBlank()) {
            var open by remember { mutableStateOf(false) }
            Text(
                if (open) m.thinking else "Thinking ▸", color = Muted, fontSize = 13.sp,
                fontStyle = FontStyle.Italic,
                modifier = Modifier.clickable { open = !open }.padding(bottom = 6.dp),
            )
        }
        if (m.text.isNotBlank()) Markdown(m.text)
        m.tools.forEach { t ->
            Spacer(Modifier.height(8.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = Surface),
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(t.name.uppercase(), color = Accent, fontSize = 11.sp,
                        fontWeight = FontWeight.Bold)
                    if (t.args.isNotBlank()) Text(
                        t.args.take(1200), color = Muted, fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace, lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
    }
}

/** Lightweight markdown: headings, bold/italic/inline-code, code fences, lists. */
@Composable
private fun Markdown(text: String) {
    // Pre-parse into (kind, content) blocks so no composable calls hide in lambdas.
    val blocks = remember(text) {
        val out = mutableListOf<Pair<String, String>>()
        var inCode = false
        val code = StringBuilder()
        for (line in text.lines()) {
            when {
                line.startsWith("```") -> {
                    if (inCode) { out.add("code" to code.toString().trimEnd()); code.clear() }
                    inCode = !inCode
                }
                inCode -> code.appendLine(line)
                line.startsWith("### ") -> out.add("h3" to line.drop(4))
                line.startsWith("## ") -> out.add("h2" to line.drop(3))
                line.startsWith("# ") -> out.add("h1" to line.drop(2))
                line.isBlank() -> out.add("gap" to "")
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") ->
                    out.add("li" to line.trimStart().drop(2))
                else -> out.add("p" to line)
            }
        }
        if (inCode && code.isNotEmpty()) out.add("code" to code.toString().trimEnd())
        out
    }
    Column {
        for ((kind, content) in blocks) {
            when (kind) {
                "code" -> { CodeBlock(content); Spacer(Modifier.height(6.dp)) }
                "h1" -> MdLine(content, 20.sp, FontWeight.Bold)
                "h2" -> MdLine(content, 18.sp, FontWeight.Bold)
                "h3" -> MdLine(content, 16.sp, FontWeight.Bold)
                "gap" -> Spacer(Modifier.height(6.dp))
                "li" -> Row { Text("•  ", color = Muted); MdLine(content, 15.sp) }
                else -> MdLine(content, 15.sp)
            }
        }
    }
}

@Composable
private fun CodeBlock(text: String) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0D0D0F))
            .horizontalScroll(rememberScrollState()).padding(12.dp),
    ) {
        Text(text, color = Ink, fontSize = 13.sp,
            fontFamily = FontFamily.Monospace, lineHeight = 18.sp)
    }
}

@Composable
private fun MdLine(text: String, size: androidx.compose.ui.unit.TextUnit,
                   weight: FontWeight = FontWeight.Normal) {
    Text(inlineMd(text), color = Ink, fontSize = size, fontWeight = weight, lineHeight = 22.sp)
}

private fun inlineMd(s: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < s.length) {
        when {
            s.startsWith("**", i) -> {
                val end = s.indexOf("**", i + 2)
                if (end > i) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(s.substring(i + 2, end))
                    }; i = end + 2
                } else { append(s[i]); i++ }
            }
            s[i] == '`' -> {
                val end = s.indexOf('`', i + 1)
                if (end > i) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace,
                        background = Surface2)) { append(s.substring(i + 1, end)) }
                    i = end + 1
                } else { append(s[i]); i++ }
            }
            s[i] == '*' || s[i] == '_' -> {
                val end = s.indexOf(s[i], i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(s.substring(i + 1, end))
                    }; i = end + 1
                } else { append(s[i]); i++ }
            }
            else -> { append(s[i]); i++ }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Composer(enabled: Boolean, modelLabel: String?,
                     onModel: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp))
                .background(Surface).padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            IconButton(onClick = {}, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.Add, "Attach", tint = Muted)
            }
            TextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text("Message", color = Muted) },
                enabled = enabled, maxLines = 6, modifier = Modifier.weight(1f),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = Ink, unfocusedTextColor = Ink,
                ),
            )
            if (text.isBlank()) {
                IconButton(onClick = {}, modifier = Modifier.size(48.dp)) {
                    Icon(MicIcon, "Dictate", tint = Muted)
                }
            } else {
                IconButton(
                    onClick = { onSend(text.trim()); text = "" },
                    enabled = enabled, modifier = Modifier.size(48.dp),
                ) {
                    Box(Modifier.size(36.dp).clip(CircleShape).background(Accent),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.KeyboardArrowUp, "Send", tint = Color.Black,
                            modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        Row(Modifier.padding(top = 6.dp, start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            AssistChip(
                onClick = onModel,
                label = {
                    Text(modelLabel ?: "Pick model", fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                },
                trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(16.dp)) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelSheet(onDismiss: () -> Unit, onPick: (String, String) -> Unit) {
    var models by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) {
                val arr = Api.get("/api/models").optJSONArray("models")
                (0 until (arr?.length() ?: 0)).map { i ->
                    val o = arr!!.getJSONObject(i)
                    Triple(o.optString("provider"), o.optString("id"), o.optString("name"))
                }
            }
        }.onSuccess { models = it }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Surface) {
        Column(Modifier.padding(horizontal = 16.dp).fillMaxHeight(0.85f)) {
            Text("Model", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(query, { query = it }, singleLine = true,
                placeholder = { Text("Search models", color = Muted) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp))
            if (models.isEmpty()) Text(
                "No models yet — add a provider API key first (drawer → Providers).",
                color = Muted, modifier = Modifier.padding(vertical = 16.dp))
            LazyColumn {
                items(models.filter {
                    query.isBlank() || it.second.contains(query, true) ||
                        it.third.contains(query, true) || it.first.contains(query, true)
                }) { (provider, id, name) ->
                    Column(
                        Modifier.fillMaxWidth().clickable { onPick(provider, id) }
                            .padding(vertical = 12.dp),
                    ) {
                        Text(name.ifBlank { id }, color = Ink, fontSize = 15.sp)
                        Text("$provider · $id", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderSheet(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var providers by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Pair<String, String>?>(null) }
    var key by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching {
            withContext(Dispatchers.IO) {
                val arr = Api.get("/api/keys").optJSONArray("providers")
                (0 until (arr?.length() ?: 0)).map { i ->
                    val o = arr!!.getJSONObject(i)
                    o.optString("label", o.optString("id")) to o.optString("envVar")
                }
            }
        }.onSuccess { providers = it }
            .onFailure { msg = "Couldn't load providers: ${it.message}" }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Surface) {
        Column(
            Modifier.padding(horizontal = 16.dp).fillMaxHeight(0.85f)
                .verticalScroll(rememberScrollState()),
        ) {
            Text("Set up your models", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Choose a provider and paste its API key.", color = Muted,
                modifier = Modifier.padding(vertical = 6.dp))
            OutlinedTextField(query, { query = it }, singleLine = true,
                placeholder = { Text("Search providers…", color = Muted) },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp))
            Spacer(Modifier.height(8.dp))
            providers.filter { query.isBlank() || it.first.contains(query, true) }
                .take(60).forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (selected == p) Surface2 else Color.Transparent)
                            .clickable { selected = p }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(p.first, color = Ink, modifier = Modifier.weight(1f))
                        Text(p.second, color = Muted, fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 150.dp))
                    }
                }
            selected?.let { p ->
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    key, { key = it }, singleLine = true,
                    label = { Text("${p.first} API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        scope.launch {
                            val (code, body) = withContext(Dispatchers.IO) {
                                Api.send("/api/keys/${p.second}", "PUT",
                                    JSONObject().put("value", key.trim()))
                            }
                            msg = if (code == 200) "Saved. Pick a model from the composer chip."
                                  else body.optString("error", "Save failed (HTTP $code)")
                            if (code == 200) key = ""
                        }
                    },
                    enabled = key.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                ) { Text("Save key") }
            }
            msg?.let { Text(it, color = Accent, modifier = Modifier.padding(vertical = 10.dp)) }
            Spacer(Modifier.height(24.dp))
        }
    }
}
