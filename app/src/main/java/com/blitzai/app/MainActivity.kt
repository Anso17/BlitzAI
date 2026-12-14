package com.blitzai.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

private val Bg = Color(0xFF0B100E)
private val Panel = Color(0xFF17201B)
private val Accent = Color(0xFFA6D34F)
private val Secondary = Color(0xFF91A096)
private val MainText = Color(0xFFF0F4EF)
private const val MODEL_NAME = "gemma-4-E2B-it.litertlm"
private const val MODEL_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
private const val MIN_MODEL_BYTES = 2_400_000_000L
private const val MODEL_SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { BlitzAiApp() }
    }
}

private enum class Section(val title: String, val symbol: String) {
    HOME("Главная", "⌂"), COACH("ИИ-тренер", "✦"), TACTICS("Тактика", "⌖"),
    STATS("Статистика", "▥"), TANKS("Танки", "▣"), ARMOR("Броня", "⬡")
}

data class ChatLine(val id: Long, val fromUser: Boolean, val text: String)
data class ChatState(
    val status: String = "Проверяем локальную модель…",
    val downloading: Boolean = false,
    val progress: Int = 0,
    val ready: Boolean = false,
    val busy: Boolean = false,
    val lines: List<ChatLine> = emptyList(),
    val error: String? = null
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()

    init { prepareModel() }

    private fun prepareModel() {
        scope.launch {
            mutex.withLock {
                val model = File(getApplication<Application>().filesDir, MODEL_NAME)
                try {
                    if (!isValidModelFile(model)) {
                        if (model.exists() && !model.delete()) {
                            error("Не удалось удалить повреждённый файл модели")
                        }
                        downloadModel(model)
                    }
                    _state.update { it.copy(status = "Загружаем Gemma в память…", downloading = false, progress = 100) }
                    val created = Engine(EngineConfig(
                        modelPath = model.absolutePath,
                        cacheDir = getApplication<Application>().cacheDir.absolutePath
                    ))
                    created.initialize()
                    engine = created
                    conversation = created.createConversation(
                        ConversationConfig(systemInstruction = Contents.of(
                            "Ты — Blitz AI, русскоязычный тренер по Tanks Blitz от Lesta Games. Отвечай естественно, короткими абзацами, без случайных цифр, звёздочек и псевдотаблиц. Не выдумывай характеристики, урон, пробитие, перезарядку, позиции и механику. Если не уверен — прямо скажи об этом и попроси уточнить танк, карту или ситуацию. Давай практические советы с учётом класса танка, укрытий, мини-карты и поддержки союзников."
                        ))
                    )
                    _state.update { it.copy(status = "Gemma 4 E2B-it готова · офлайн", ready = true, error = null) }
                } catch (e: Exception) {
                    _state.update { it.copy(status = "Не удалось запустить модель", downloading = false, ready = false, error = e.message ?: e.javaClass.simpleName) }
                }
            }
        }
    }

    private fun isValidModelFile(file: File): Boolean {
        if (!file.isFile || file.length() < MIN_MODEL_BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
        return actualHash.equals(MODEL_SHA256, ignoreCase = true)
    }

    private fun downloadModel(destination: File) {
        _state.update { it.copy(status = "Скачиваем Gemma 4 · около 2,59 ГБ", downloading = true, progress = 0) }
        val temp = File(destination.parentFile, "$MODEL_NAME.part")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 120_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "BlitzAI-Android")
                connect()
            }
            val code = connection.responseCode
            if (code !in 200..299) error("Сервер модели ответил HTTP $code")
            val total = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            connection.inputStream.use { input ->
                temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloaded += count
                        if (total > 0) {
                            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 99)
                            _state.update { it.copy(progress = percent, status = "Скачиваем Gemma · ${percent}%") }
                        }
                    }
                }
            }
            if (downloaded < MIN_MODEL_BYTES) error("Файл модели неполный: $downloaded байт. Проверь интернет и свободное место.")
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualHash.equals(MODEL_SHA256, ignoreCase = true)) {
                error("Контрольная сумма модели не совпала. Файл удалён, попробуй скачать заново.")
            }
            if (destination.exists() && !destination.delete()) error("Не удалось заменить старый файл модели")
            if (!temp.renameTo(destination)) error("Не удалось сохранить файл модели")
            _state.update { it.copy(progress = 100) }
        } catch (e: Exception) {
            if (temp.exists()) temp.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }

    fun send(text: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || !_state.value.ready || _state.value.busy) return
        val userLine = ChatLine(System.nanoTime(), true, prompt)
        val answerLine = ChatLine(System.nanoTime() + 1, false, "")
        _state.update { it.copy(lines = it.lines + userLine + answerLine, busy = true, error = null) }
        scope.launch {
            try {
                conversation!!.sendMessageAsync(prompt).collect { chunk ->
                    val piece = chunk.toString()
                    if (piece.isNotEmpty()) {
                        _state.update { current ->
                            val updated = current.lines.toMutableList()
                            val last = updated.lastOrNull()
                            if (last != null && !last.fromUser) updated[updated.lastIndex] = last.copy(text = last.text + piece)
                            current.copy(lines = updated)
                        }
                    }
                }
            } catch (e: Exception) {
                val message = e.message ?: "Ошибка генерации"
                _state.update { current ->
                    val updated = current.lines.toMutableList()
                    val last = updated.lastOrNull()
                    if (last != null && !last.fromUser) {
                        updated[updated.lastIndex] = last.copy(text = "Не удалось получить ответ: $message")
                    }
                    current.copy(lines = updated, error = message)
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    override fun onCleared() {
        scope.launch {
            conversation?.close()
            conversation = null
            engine?.close()
            engine = null
            executor.shutdown()
        }.invokeOnCompletion { scope.cancel() }
        super.onCleared()
    }
}

@Composable
fun BlitzAiApp() {
    var selected by remember { mutableStateOf(Section.HOME) }
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Panel, onBackground = MainText, onSurface = MainText)) {
        Column(Modifier.fillMaxSize().background(Bg)) {
            Column(Modifier.weight(1f).padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("BLITZ", color = Accent, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Text(" AI", color = MainText, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    Text("v0.4.0 · LOCAL AI", color = Secondary, fontSize = 9.sp)
                }
                Spacer(Modifier.height(14.dp))
                when (selected) {
                    Section.HOME -> HomeScreen(onCoach = { selected = Section.COACH })
                    Section.COACH -> CoachScreen()
                    Section.TACTICS -> TacticsScreen()
                    Section.STATS -> StatsScreen()
                    Section.TANKS -> TanksScreen()
                    Section.ARMOR -> ArmorInspectorScreen()
                }
            }
            NavigationBar(containerColor = Panel) {
                Section.entries.forEach { section ->
                    NavigationBarItem(selected = selected == section, onClick = { selected = section },
                        icon = { Text(section.symbol, fontSize = 18.sp) },
                        label = { Text(section.title, fontSize = 9.sp, maxLines = 1) })
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(onCoach: () -> Unit) {
    Text("БОЕВОЙ ЦЕНТР", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text("Добро пожаловать.", color = MainText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
    Text("Твой персональный помощник в Blitz.", color = Secondary, fontSize = 13.sp)
    Spacer(Modifier.height(18.dp))
    Card(colors = CardDefaults.cardColors(containerColor = Panel), onClick = onCoach) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text("BLITZ AI COACH", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Спроси у Gemma, как выиграть следующий бой.", color = MainText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Открыть ИИ-тренер →", color = Accent, fontSize = 13.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    Text("ВОЗМОЖНОСТИ", color = MainText, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    listOf("ИИ-тренер · локальная Gemma", "Тактика · следующий этап", "Статистика · следующий этап", "База танков · следующий этап").forEach {
        Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
            Text(it, Modifier.padding(14.dp), color = MainText, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CoachScreen(vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Text("ИИ-ТРЕНЕР", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text("Gemma 4 E2B-it", color = MainText, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text(state.status, color = Secondary, fontSize = 11.sp)
        if (state.downloading) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth(), color = Accent)
            Text("${state.progress}% · загрузка модели около 2,6 ГБ", color = Secondary, fontSize = 10.sp)
        }
        state.error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 11.sp) }
        Spacer(Modifier.height(10.dp))
        if (state.lines.isEmpty()) {
            Text("Привет! Я локальный тренер Blitz AI. Могу помочь с выбором позиции, игрой от брони, пробитием и тактикой.", color = MainText, fontSize = 14.sp)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.lines, key = { it.id }) { line ->
                Surface(color = if (line.fromUser) Color(0xFF293622) else Panel, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(if (line.fromUser) "ТЫ" else "GEMMA", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(line.text.ifEmpty { if (state.busy && !line.fromUser) "Думаю…" else "" }, color = MainText, fontSize = 13.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text("Спроси о тактике…") }, singleLine = false,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                enabled = state.ready && !state.busy)
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.send(input); input = "" }, enabled = state.ready && !state.busy && input.isNotBlank()) { Text("➤") }
        }
    }
}

@Composable
private fun SimpleScreen(title: String, description: String) {
    Text("BLITZ AI / MODULE", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    Text(title, color = MainText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Text(description, color = Secondary, fontSize = 14.sp)
}


private data class BattleRecord(val damage: Int, val victory: Boolean, val survived: Boolean, val kills: Int, val tank: String)

@Composable private fun TacticsScreen() {
    val context = LocalContext.current
    var map by remember { mutableStateOf("Малиновка") }
    var role by remember { mutableStateOf("Тяжёлый") }
    var phase by remember { mutableStateOf("Начало") }
    var hp by remember { mutableFloatStateOf(75f) }
    var enemyAdvantage by remember { mutableStateOf(false) }
    var alliesNearby by remember { mutableStateOf(true) }
    var flankLost by remember { mutableStateOf(false) }
    val maps = listOf("Малиновка", "Энск", "Рудники", "Песчаная река", "Миддлбург", "Балтийский щит", "Виноградники")
    val mapHint = when (map) {
        "Малиновка" -> "Открытая карта: не пересекай простреливаемые поля без укрытия. Контролируй рельеф и кусты."
        "Энск" -> "Городская карта: используй углы зданий, не выезжай под несколько стволов и следи за обходом."
        "Рудники" -> "Важны высота и контроль центра. Не отдавай позицию без размена или поддержки."
        "Песчаная река" -> "Много открытых прострелов и рельефа. Не задерживайся на гребне после выстрела."
        "Балтийский щит" -> "Видеоразбор MAD MAKS рассматривает раскатки для обоих респаунов и разных классов техники."
        "Виноградники" -> "Видеоразбор MAD MAKS рассматривает позиции для обоих респаунов и разных классов техники."
        else -> "Используй здания и рельеф для смены позиции. Не отделяйся от союзников на фланге."
    }
    val priority = when {
        hp <= 20f -> "Критический запас прочности: прекрати размен HP. Уйди за надёжное укрытие, сохрани танк для поздней стадии и стреляй только без ответного урона."
        enemyAdvantage && !alliesNearby -> "Противник численно сильнее, а поддержки рядом нет: не принимай бой в одиночку. Отступи к союзникам и сократи число направлений, с которых по тебе могут стрелять."
        flankLost -> "Фланг проигрывается: заранее отходи на следующую линию обороны. Не пытайся удержать позицию ценой гарантированного окружения."
        hp <= 45f -> "Прочности мало: играй от перезарядки противника и укрытий. Не принимай размен один к одному, если он не даёт решающего преимущества."
        !alliesNearby -> "Ты оторвался от команды: проверь мини-карту и сблизься с союзниками. Изолированная позиция опасна даже при преимуществе по HP."
        else -> "Сохраняй поддержку союзников, проверяй мини-карту после каждого выстрела и меняй позицию, если направление перестало приносить пользу."
    }
    val roleHint = when (role) {
        "Тяжёлый" -> "Роль: первая линия и размен от брони/укрытий. Не подставляй борта и не оставайся один против нескольких стволов."
        "Средний" -> "Роль: поддержка и смена фланга. Наказывай противника, который занят союзником; не начинай одиночный пуш."
        "Лёгкий" -> "Роль: разведка и контроль информации. Не стой на открытом месте ради урона; после обнаружения меняй позицию."
        else -> "Роль: огневая поддержка. Держи дистанцию и пути отхода, не позволяй противнику безопасно сократить дистанцию."
    }
    Column(Modifier.fillMaxSize()) {
        Text("ТАКТИЧЕСКИЙ ЦЕНТР", color=Accent, fontSize=10.sp, fontWeight=FontWeight.Bold)
        Text("Сценарный помощник", color=MainText, fontSize=22.sp, fontWeight=FontWeight.Bold)
        Text("Выбери условия боя — рекомендации пересчитываются сразу.", color=Secondary, fontSize=11.sp)
        LazyColumn(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item {
                Text("КАРТА", color=Accent, fontSize=10.sp)
                maps.chunked(2).forEach { pair -> Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    pair.forEach { m -> FilterChip(selected=map==m,onClick={map=m},label={Text(m,fontSize=10.sp)}) }
                } }
            }
            item {
                Text("КЛАСС ТАНКА", color=Accent, fontSize=10.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    listOf("Лёгкий","Средний","Тяжёлый","ПТ-САУ").forEach { t -> FilterChip(selected=role==t,onClick={role=t},label={Text(t,fontSize=10.sp)}) }
                }
            }
            item {
                Text("СТАДИЯ БОЯ", color=Accent, fontSize=10.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    listOf("Начало","Середина","Конец").forEach { p -> FilterChip(selected=phase==p,onClick={phase=p},label={Text(p,fontSize=10.sp)}) }
                }
                Text("ТВОЯ ПРОЧНОСТЬ: ${hp.toInt()}%", color=MainText, fontSize=11.sp)
                Slider(value=hp,onValueChange={hp=it},valueRange=1f..100f)
            }
            item {
                Text("ОБСТАНОВКА", color=Accent, fontSize=10.sp)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=enemyAdvantage,onCheckedChange={enemyAdvantage=it})
                    Text("У противника численное преимущество", color=MainText, fontSize=11.sp)
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=alliesNearby,onCheckedChange={alliesNearby=it})
                    Text("Рядом есть союзники", color=MainText, fontSize=11.sp)
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=flankLost,onCheckedChange={flankLost=it})
                    Text("Мой фланг теряется", color=MainText, fontSize=11.sp)
                }
            }
            item {
                Card(colors=CardDefaults.cardColors(containerColor=Panel)) {
                    Column(Modifier.padding(14.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("ПРИОРИТЕТНОЕ ДЕЙСТВИЕ", color=Accent, fontWeight=FontWeight.Bold, fontSize=11.sp)
                        Text(priority, color=MainText, fontSize=14.sp)
                        Divider(color=Secondary.copy(alpha=0.25f))
                        Text("РОЛЬ ТАНКА", color=Accent, fontWeight=FontWeight.Bold, fontSize=11.sp)
                        Text(roleHint, color=MainText, fontSize=12.sp)
                        Divider(color=Secondary.copy(alpha=0.25f))
                        Text("ОСОБЕННОСТИ КАРТЫ", color=Accent, fontWeight=FontWeight.Bold, fontSize=11.sp)
                        Text(mapHint, color=MainText, fontSize=12.sp)
if (map == "Балтийский щит") {
    Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=lIMqm1LJIYU"))) }) { Text("Видеоразбор MAD MAKS") }
}
if (map == "Виноградники") {
    Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=TUEDO4P7Uro"))) }) { Text("Видеоразбор MAD MAKS") }
}
                        Text("Стадия боя: $phase. Это набор тактических правил, а не анализ текущего матча или серверных данных.", color=Secondary, fontSize=10.sp)
                    }
                }
            }
        }
    }
}

@Composable private fun StatsScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("blitz_stats", 0) }
    var damage by remember { mutableStateOf("") }
    var kills by remember { mutableStateOf("0") }
    var tank by remember { mutableStateOf("ИС-7") }
    var victory by remember { mutableStateOf(true) }
    var survived by remember { mutableStateOf(true) }
    var revision by remember { mutableIntStateOf(0) }
    val tanks = listOf("ИС-7", "E 100", "Объект 140", "Leopard 1", "T110E5", "Другой")
    val records = remember(revision) {
        prefs.getString("records", "").orEmpty().split(";").filter { it.isNotBlank() }.mapNotNull { row ->
            val p = row.split(",")
            runCatching {
                when (p.size) {
                    3 -> BattleRecord(p[0].toInt(), p[1]=="1", p[2]=="1", 0, "Не указан")
                    5 -> BattleRecord(p[0].toInt(), p[1]=="1", p[2]=="1", p[3].toInt(), p[4])
                    else -> null
                }
            }.getOrNull()
        }
    }
    val count = records.size
    val wins = records.count { it.victory }
    val avgDamage = if (count==0) 0 else records.sumOf { it.damage } / count
    val avgKills = if (count==0) 0.0 else records.sumOf { it.kills }.toDouble() / count
    val winRate = if (count==0) 0 else wins * 100 / count
    val survival = if (count==0) 0 else records.count { it.survived } * 100 / count
    Column(Modifier.fillMaxSize()) {
        Text("СТАТИСТИКА ИГРОКА", color=Accent, fontSize=10.sp, fontWeight=FontWeight.Bold)
        Text("Журнал боёв", color=MainText, fontSize=22.sp, fontWeight=FontWeight.Bold)
        LazyColumn(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item {
                Card(colors=CardDefaults.cardColors(containerColor=Panel)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text("СВОДКА", color=Accent, fontWeight=FontWeight.Bold, fontSize=10.sp)
                        Text("Боёв: $count  ·  Побед: $wins  ·  Винрейт: $winRate%", color=MainText)
                        Text("Средний урон: $avgDamage  ·  Средние фраги: ${"%.2f".format(avgKills)}", color=MainText)
                        Text("Выживаемость: $survival%", color=MainText)
                    }
                }
            }
            item {
                Text("ДОБАВИТЬ БОЙ", color=Accent, fontWeight=FontWeight.Bold, fontSize=11.sp)
                Text("ТАНК", color=Secondary, fontSize=10.sp)
                tanks.chunked(3).forEach { row -> Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    row.forEach { t -> FilterChip(selected=tank==t,onClick={tank=t},label={Text(t,fontSize=10.sp)}) }
                } }
                OutlinedTextField(value=damage,onValueChange={damage=it.filter(Char::isDigit).take(5)},modifier=Modifier.fillMaxWidth(),label={Text("Нанесённый урон")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
                OutlinedTextField(value=kills,onValueChange={kills=it.filter(Char::isDigit).take(2)},modifier=Modifier.fillMaxWidth(),label={Text("Уничтожено танков")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
                Row {
                    FilterChip(selected=victory,onClick={victory=true},label={Text("Победа")})
                    FilterChip(selected=!victory,onClick={victory=false},label={Text("Поражение")})
                    FilterChip(selected=survived,onClick={survived=true},label={Text("Выжил")})
                    FilterChip(selected=!survived,onClick={survived=false},label={Text("Уничтожен")})
                }
                Button(onClick={
                    val d=damage.toIntOrNull(); val k=kills.toIntOrNull()
                    if(d!=null && k!=null) {
                        val row=listOf(d.toString(),if(victory)"1" else "0",if(survived)"1" else "0",k.toString(),tank.replace(","," ")).joinToString(",")
                        val old=prefs.getString("records","").orEmpty()
                        prefs.edit().putString("records",if(old.isBlank()) row else "$old;$row").apply()
                        revision++; damage=""; kills="0"
                    }
                },enabled=damage.toIntOrNull()!=null && kills.toIntOrNull()!=null,modifier=Modifier.fillMaxWidth()) { Text("Сохранить бой") }
            }
            item {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("ПОСЛЕДНИЕ БОИ", color=MainText, fontWeight=FontWeight.Bold, modifier=Modifier.weight(1f))
                    TextButton(onClick={prefs.edit().remove("records").apply();revision++},enabled=count>0) { Text("Очистить") }
                }
            }
            items(records.takeLast(50).reversed()) { b ->
                Card(colors=CardDefaults.cardColors(containerColor=Panel)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(if(b.victory)"ПОБЕДА" else "ПОРАЖЕНИЕ", color=if(b.victory)Accent else Color(0xFFFF8A80), fontWeight=FontWeight.Bold, modifier=Modifier.weight(1f), fontSize=11.sp)
                            Text(b.tank, color=Secondary, fontSize=10.sp)
                        }
                        Text("Урон: ${b.damage}  ·  Фраги: ${b.kills}  ·  ${if(b.survived)"выжил" else "уничтожен"}", color=MainText, fontSize=11.sp)
                    }
                }
            }
        }
    }
}
@Composable private fun TanksScreen() {
 val context = LocalContext.current
 val catalog = remember(context) { runCatching { ClientTankCatalog.load(context) }.getOrDefault(emptyList()) }
 var query by remember { mutableStateOf("") }
 var tier by remember { mutableIntStateOf(0) }
 val filtered = remember(catalog, query, tier) {
  catalog.filter { tank ->
   (tier == 0 || tank.tier == tier) &&
   (tank.displayName.contains(query, true) || tank.nationName.contains(query, true) || tank.internalName.contains(query, true))
  }
 }
 Column(Modifier.fillMaxSize()) {
  Text("СПРАВОЧНИК ТЕХНИКИ",color=Accent,fontSize=10.sp,fontWeight=FontWeight.Bold)
  Text("Танки из клиента Lesta",color=MainText,fontSize=22.sp,fontWeight=FontWeight.Bold)
  Text("Клиент ${ClientTankCatalog.CLIENT_VERSION} · записей: ${catalog.size}",color=Secondary,fontSize=10.sp)
  OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),placeholder={Text("Поиск по названию или нации")},singleLine=true)
  Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
   listOf(0,5,6,7,8,9,10).forEach { t -> FilterChip(selected=tier==t,onClick={tier=t},label={Text(if(t==0)"Все" else "Ур. $t",fontSize=9.sp)}) }
  }
  if (catalog.isEmpty()) {
   Text("Каталог ещё не встроен в эту сборку. Проверь обновление приложения.",color=Color(0xFFFFC56B),fontSize=12.sp)
  } else {
   Text("Найдено: ${filtered.size}",color=Secondary,fontSize=10.sp)
   LazyColumn {
    items(filtered, key={it.id}) { tank ->
     Card(Modifier.fillMaxWidth().padding(vertical=3.dp),colors=CardDefaults.cardColors(containerColor=Panel)) {
      Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
       Text(tank.displayName,color=MainText,fontWeight=FontWeight.Bold)
       Text("${tank.nationName} · ${tank.className} · уровень ${tank.tier}",color=Secondary,fontSize=11.sp)
       Text("Броневых зон корпуса: ${tank.hullArmor.size} · башен: ${tank.turrets.size}",color=Accent,fontSize=10.sp)
      }
     }
    }
   }
  }
  Text("Источник: игровые XML-списки и описания техники. Названия пока внутренние; локализация будет подключена отдельно.",color=Secondary,fontSize=10.sp)
 }
}

@Composable private fun ArmorInspectorScreen() {
    val context = LocalContext.current
    val catalog = remember(context) { runCatching { ClientTankCatalog.load(context) }.getOrDefault(emptyList()) }
    var selectedTankId by remember { mutableStateOf("ussr_Object_140") }
    var selectedZone by remember { mutableStateOf("armor_1") }
    var turretSelected by remember { mutableStateOf(false) }
    var thickness by remember { mutableStateOf("120") }
    var screenThickness by remember { mutableStateOf("0") }
    var screenGap by remember { mutableStateOf("0") }
    var angle by remember { mutableFloatStateOf(30f) }
    var penetration by remember { mutableStateOf("220") }
    var caliber by remember { mutableStateOf("100") }
    var shell by remember { mutableStateOf(ShellKind.AP) }
    var search by remember { mutableStateOf("") }
    var showTankList by remember { mutableStateOf(false) }
    val tank = catalog.firstOrNull { it.id == selectedTankId } ?: catalog.firstOrNull()
    val zones = if (turretSelected) tank?.turrets?.firstOrNull()?.armor.orEmpty() else tank?.hullArmor.orEmpty()
    val selectedArmor = zones.firstOrNull { it.id == selectedZone } ?: zones.firstOrNull()
    val plateThickness = thickness.toDoubleOrNull()
    val pen = penetration.toDoubleOrNull()
    val cal = caliber.toDoubleOrNull()
    val result = if (plateThickness != null && pen != null && cal != null && plateThickness > 0 && pen > 0 && cal > 0) {
        runCatching {
            BlitzArmorEngine.calculate(
                ShellProfile("Выбранный снаряд", shell, pen, cal),
                ArmorPlate(selectedZone, plateThickness, angle.toDouble(), screenThickness.toDoubleOrNull() ?: 0.0, screenGap.toDoubleOrNull() ?: 0.0)
            )
        }.getOrNull()
    } else null

    Column(Modifier.fillMaxSize()) {
        Text("BLITZ AI / ARMOR INSPECTOR", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text("Инспектор брони", color = MainText, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text("Игровые данные клиента ${ClientTankCatalog.CLIENT_VERSION}", color = Secondary, fontSize = 11.sp)
        Text("3D-схема · вращай модель пальцем", color = Accent, fontSize = 10.sp)
        AndroidView(factory = { context -> Armor3DView(context) }, update = { it.setSelectedPlate(selectedZone) }, modifier = Modifier.fillMaxWidth().height(180.dp))
        Text("Внимание: 3D пока схематичная. Значения ниже — реальные зоны armor_N из XML, но их положение ещё не сопоставлено с геометрией.", color = Secondary, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("ТАНК-ЦЕЛЬ", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(tank?.let { "${it.displayName} · ${it.nationName} · ур. ${it.tier}" } ?: "Каталог не загружен", color = MainText)
                OutlinedTextField(value=search,onValueChange={search=it},modifier=Modifier.fillMaxWidth(),placeholder={Text("Найти танк")},singleLine=true)
                Button(onClick={showTankList=!showTankList},modifier=Modifier.fillMaxWidth(),enabled=catalog.isNotEmpty()) { Text(if(showTankList)"Скрыть список" else "Выбрать танк · ${catalog.size}") }
                if (showTankList) {
                    catalog.filter { it.displayName.contains(search,true) || it.internalName.contains(search,true) }.take(100).forEach { candidate ->
                        TextButton(onClick={
                            selectedTankId=candidate.id
                            turretSelected=false
                            selectedZone=candidate.hullArmor.firstOrNull()?.id ?: "armor_1"
                            thickness=candidate.hullArmor.firstOrNull()?.thicknessMm?.toInt()?.toString() ?: "120"
                            showTankList=false
                        },modifier=Modifier.fillMaxWidth()) {
                            Text("${candidate.displayName} · ${candidate.nationName} · T${candidate.tier}",color=MainText)
                        }
                    }
                }
            }
            item {
                Text("УЗЕЛ БРОНИ", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    FilterChip(selected=!turretSelected,onClick={turretSelected=false;selectedZone=tank?.hullArmor?.firstOrNull()?.id ?: "armor_1";thickness=tank?.hullArmor?.firstOrNull()?.thicknessMm?.toInt()?.toString() ?: "120"},label={Text("Корпус")})
                    FilterChip(selected=turretSelected,onClick={turretSelected=true;selectedZone=tank?.turrets?.firstOrNull()?.armor?.firstOrNull()?.id ?: "armor_1";thickness=tank?.turrets?.firstOrNull()?.armor?.firstOrNull()?.thicknessMm?.toInt()?.toString() ?: "120"},label={Text("Башня")})
                }
                Text("Исходные зоны брони (не привязаны к лобу/борту без 3D-геометрии)",color=Secondary,fontSize=10.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    zones.forEach { zone ->
                        FilterChip(selected=selectedZone==zone.id,onClick={selectedZone=zone.id;thickness=zone.thicknessMm.toInt().toString()},label={Text("${zone.id}: ${zone.thicknessMm.toInt()} мм",fontSize=9.sp)})
                    }
                }
                OutlinedTextField(value=thickness,onValueChange={thickness=it.filter(Char::isDigit).take(3)},label={Text("Толщина выбранной зоны, мм")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                Text("Угол встречи: ${angle.toInt()}°", color = MainText)
                Slider(value = angle, onValueChange = { angle = it }, valueRange = 0f..89f)
                OutlinedTextField(value=screenThickness,onValueChange={screenThickness=it.filter(Char::isDigit).take(3)},label={Text("Толщина экрана/гусеницы, мм")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                OutlinedTextField(value=screenGap,onValueChange={screenGap=it.filter(Char::isDigit).take(3)},label={Text("Зазор до основной брони, см")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            }
            item {
                Text("АТАКУЮЩИЙ СНАРЯД", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(ShellKind.AP, ShellKind.APCR, ShellKind.HEAT, ShellKind.HE).forEach {
                        FilterChip(selected = shell == it, onClick = { shell = it }, label = { Text(it.name) })
                    }
                }
                OutlinedTextField(value=penetration,onValueChange={penetration=it.filter(Char::isDigit).take(3)},label={Text("Номинальное пробитие, мм")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                OutlinedTextField(value=caliber,onValueChange={caliber=it.filter(Char::isDigit).take(3)},label={Text("Калибр, мм")},modifier=Modifier.fillMaxWidth(),singleLine=true)
            }
            item {
                Card(colors=CardDefaults.cardColors(containerColor=Panel)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text("РЕЗУЛЬТАТ МОДЕЛИ",color=Accent,fontWeight=FontWeight.Bold,fontSize=11.sp)
                        if(result==null) Text("Введи корректные числовые параметры.",color=Secondary)
                        else {
                            Text(result.result,color=if(result.estimatedChancePercent>=70) Accent else Color(0xFFFFC56B),fontSize=16.sp,fontWeight=FontWeight.Bold)
                            Text("Приведённая броня: ${"%.1f".format(result.effectiveArmorMm)} мм",color=MainText)
                            Text("Диапазон пробития: ${result.minimumPenetrationMm.toInt()}–${result.maximumPenetrationMm.toInt()} мм",color=MainText)
                            Text("Расчётная вероятность: ${result.estimatedChancePercent}%",color=MainText)
                            result.notes.forEach { Text("• $it",color=Secondary,fontSize=10.sp) }
                        }
                    }
                }
                Text("Расчёт инженерный, не серверная симуляция. Нумерация armor_N сохраняется из клиента; фактический угол и экранные слои задаются вручную до подключения коллизионной геометрии.",color=Secondary,fontSize=10.sp)
            }
        }
    }
}ackage com.blitzai.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

private val Bg = Color(0xFF0B100E)
private val Panel = Color(0xFF17201B)
private val Accent = Color(0xFFA6D34F)
private val Secondary = Color(0xFF91A096)
private val MainText = Color(0xFFF0F4EF)
private const val MODEL_NAME = "gemma-4-E2B-it.litertlm"
private const val MODEL_URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm"
private const val MIN_MODEL_BYTES = 2_400_000_000L
private const val MODEL_SHA256 = "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { BlitzAiApp() }
    }
}

private enum class Section(val title: String, val symbol: String) {
    HOME("Главная", "⌂"), COACH("ИИ-тренер", "✦"), TACTICS("Тактика", "⌖"),
    STATS("Статистика", "▥"), TANKS("Танки", "▣"), ARMOR("Броня", "⬡")
}

data class ChatLine(val id: Long, val fromUser: Boolean, val text: String)
data class ChatState(
    val status: String = "Проверяем локальную модель…",
    val downloading: Boolean = false,
    val progress: Int = 0,
    val ready: Boolean = false,
    val busy: Boolean = false,
    val lines: List<ChatLine> = emptyList(),
    val error: String? = null
)

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val executor = Executors.newSingleThreadExecutor()
    private val dispatcher = executor.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state.asStateFlow()

    init { prepareModel() }

    private fun prepareModel() {
        scope.launch {
            mutex.withLock {
                val model = File(getApplication<Application>().filesDir, MODEL_NAME)
                try {
                    if (!isValidModelFile(model)) {
                        if (model.exists() && !model.delete()) {
                            error("Не удалось удалить повреждённый файл модели")
                        }
                        downloadModel(model)
                    }
                    _state.update { it.copy(status = "Загружаем Gemma в память…", downloading = false, progress = 100) }
                    val created = Engine(EngineConfig(
                        modelPath = model.absolutePath,
                        cacheDir = getApplication<Application>().cacheDir.absolutePath
                    ))
                    created.initialize()
                    engine = created
                    conversation = created.createConversation(
                        ConversationConfig(systemInstruction = Contents.of(
                            "Ты — Blitz AI, русскоязычный тренер по Tanks Blitz от Lesta Games. Отвечай естественно, короткими абзацами, без случайных цифр, звёздочек и псевдотаблиц. Не выдумывай характеристики, урон, пробитие, перезарядку, позиции и механику. Если не уверен — прямо скажи об этом и попроси уточнить танк, карту или ситуацию. Давай практические советы с учётом класса танка, укрытий, мини-карты и поддержки союзников."
                        ))
                    )
                    _state.update { it.copy(status = "Gemma 4 E2B-it готова · офлайн", ready = true, error = null) }
                } catch (e: Exception) {
                    _state.update { it.copy(status = "Не удалось запустить модель", downloading = false, ready = false, error = e.message ?: e.javaClass.simpleName) }
                }
            }
        }
    }

    private fun isValidModelFile(file: File): Boolean {
        if (!file.isFile || file.length() < MIN_MODEL_BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
        return actualHash.equals(MODEL_SHA256, ignoreCase = true)
    }

    private fun downloadModel(destination: File) {
        _state.update { it.copy(status = "Скачиваем Gemma 4 · около 2,59 ГБ", downloading = true, progress = 0) }
        val temp = File(destination.parentFile, "$MODEL_NAME.part")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30_000
                readTimeout = 120_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "BlitzAI-Android")
                connect()
            }
            val code = connection.responseCode
            if (code !in 200..299) error("Сервер модели ответил HTTP $code")
            val total = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            connection.inputStream.use { input ->
                temp.outputStream().buffered().use { output ->
                    val buffer = ByteArray(1024 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloaded += count
                        if (total > 0) {
                            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 99)
                            _state.update { it.copy(progress = percent, status = "Скачиваем Gemma · ${percent}%") }
                        }
                    }
                }
            }
            if (downloaded < MIN_MODEL_BYTES) error("Файл модели неполный: $downloaded байт. Проверь интернет и свободное место.")
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actualHash.equals(MODEL_SHA256, ignoreCase = true)) {
                error("Контрольная сумма модели не совпала. Файл удалён, попробуй скачать заново.")
            }
            if (destination.exists() && !destination.delete()) error("Не удалось заменить старый файл модели")
            if (!temp.renameTo(destination)) error("Не удалось сохранить файл модели")
            _state.update { it.copy(progress = 100) }
        } catch (e: Exception) {
            if (temp.exists()) temp.delete()
            throw e
        } finally {
            connection?.disconnect()
        }
    }

    fun send(text: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || !_state.value.ready || _state.value.busy) return
        val userLine = ChatLine(System.nanoTime(), true, prompt)
        val answerLine = ChatLine(System.nanoTime() + 1, false, "")
        _state.update { it.copy(lines = it.lines + userLine + answerLine, busy = true, error = null) }
        scope.launch {
            try {
                conversation!!.sendMessageAsync(prompt).collect { chunk ->
                    val piece = chunk.toString()
                    if (piece.isNotEmpty()) {
                        _state.update { current ->
                            val updated = current.lines.toMutableList()
                            val last = updated.lastOrNull()
                            if (last != null && !last.fromUser) updated[updated.lastIndex] = last.copy(text = last.text + piece)
                            current.copy(lines = updated)
                        }
                    }
                }
            } catch (e: Exception) {
                val message = e.message ?: "Ошибка генерации"
                _state.update { current ->
                    val updated = current.lines.toMutableList()
                    val last = updated.lastOrNull()
                    if (last != null && !last.fromUser) {
                        updated[updated.lastIndex] = last.copy(text = "Не удалось получить ответ: $message")
                    }
                    current.copy(lines = updated, error = message)
                }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    override fun onCleared() {
        scope.launch {
            conversation?.close()
            conversation = null
            engine?.close()
            engine = null
            executor.shutdown()
        }.invokeOnCompletion { scope.cancel() }
        super.onCleared()
    }
}

@Composable
fun BlitzAiApp() {
    var selected by remember { mutableStateOf(Section.HOME) }
    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Panel, onBackground = MainText, onSurface = MainText)) {
        Column(Modifier.fillMaxSize().background(Bg)) {
            Column(Modifier.weight(1f).padding(horizontal = 18.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("BLITZ", color = Accent, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Text(" AI", color = MainText, fontSize = 25.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    Text("v0.4.0 · LOCAL AI", color = Secondary, fontSize = 9.sp)
                }
                Spacer(Modifier.height(14.dp))
                when (selected) {
                    Section.HOME -> HomeScreen(onCoach = { selected = Section.COACH })
                    Section.COACH -> CoachScreen()
                    Section.TACTICS -> TacticsScreen()
                    Section.STATS -> StatsScreen()
                    Section.TANKS -> TanksScreen()
                    Section.ARMOR -> ArmorInspectorScreen()
                }
            }
            NavigationBar(containerColor = Panel) {
                Section.entries.forEach { section ->
                    NavigationBarItem(selected = selected == section, onClick = { selected = section },
                        icon = { Text(section.symbol, fontSize = 18.sp) },
                        label = { Text(section.title, fontSize = 9.sp, maxLines = 1) })
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(onCoach: () -> Unit) {
    Text("БОЕВОЙ ЦЕНТР", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text("Добро пожаловать.", color = MainText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
    Text("Твой персональный помощник в Blitz.", color = Secondary, fontSize = 13.sp)
    Spacer(Modifier.height(18.dp))
    Card(colors = CardDefaults.cardColors(containerColor = Panel), onClick = onCoach) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Text("BLITZ AI COACH", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Спроси у Gemma, как выиграть следующий бой.", color = MainText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Открыть ИИ-тренер →", color = Accent, fontSize = 13.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    Text("ВОЗМОЖНОСТИ", color = MainText, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    listOf("ИИ-тренер · локальная Gemma", "Тактика · следующий этап", "Статистика · следующий этап", "База танков · следующий этап").forEach {
        Card(Modifier.fillMaxWidth().padding(bottom = 8.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
            Text(it, Modifier.padding(14.dp), color = MainText, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CoachScreen(vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Text("ИИ-ТРЕНЕР", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text("Gemma 4 E2B-it", color = MainText, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text(state.status, color = Secondary, fontSize = 11.sp)
        if (state.downloading) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth(), color = Accent)
            Text("${state.progress}% · загрузка модели около 2,6 ГБ", color = Secondary, fontSize = 10.sp)
        }
        state.error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 11.sp) }
        Spacer(Modifier.height(10.dp))
        if (state.lines.isEmpty()) {
            Text("Привет! Я локальный тренер Blitz AI. Могу помочь с выбором позиции, игрой от брони, пробитием и тактикой.", color = MainText, fontSize = 14.sp)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.lines, key = { it.id }) { line ->
                Surface(color = if (line.fromUser) Color(0xFF293622) else Panel, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(if (line.fromUser) "ТЫ" else "GEMMA", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(line.text.ifEmpty { if (state.busy && !line.fromUser) "Думаю…" else "" }, color = MainText, fontSize = 13.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f),
                placeholder = { Text("Спроси о тактике…") }, singleLine = false,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                enabled = state.ready && !state.busy)
            Spacer(Modifier.width(8.dp))
            Button(onClick = { vm.send(input); input = "" }, enabled = state.ready && !state.busy && input.isNotBlank()) { Text("➤") }
        }
    }
}

@Composable
private fun SimpleScreen(title: String, description: String) {
    Text("BLITZ AI / MODULE", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    Text(title, color = MainText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    Text(description, color = Secondary, fontSize = 14.sp)
}


private data class BattleRecord(val damage: Int, val victory: Boolean, val survived: Boolean, val kills: Int, val tank: String)

@Composable private fun TacticsScreen() {
    val context = LocalContext.current
    var map by remember { mutableStateOf("Малиновка") }
    var role by remember { mutableStateOf("Тяжёлый") }
    var phase by remember { mutableStateOf("Начало") }
    var hp by remember { mutableFloatStateOf(75f) }
    var enemyAdvantage by remember { mutableStateOf(false) }
    var alliesNearby by remember { mutableStateOf(true) }
    var flankLost by remember { mutableStateOf(false) }
    val maps = listOf("Малиновка", "Энск", "Рудники", "Песчаная река", "Миддлбург", "Балтийский щит", "Виноградники")
    val mapHint = when (map) {
        "Малиновка" -> "Открытая карта: не пересекай простреливаемые поля без укрытия. Контролируй рельеф и кусты."
        "Энск" -> "Городская карта: используй углы зданий, не выезжай под несколько стволов и следи за обходом."
        "Рудники" -> "Важны высота и контроль центра. Не отдавай позицию без размена или поддержки."
        "Песчаная река" -> "Много открытых прострелов и рельефа. Не задерживайся на гребне после выстрела."
        "Балтийский щит" -> "Видеоразбор MAD MAKS рассматривает раскатки для обоих респаунов и разных классов техники."
        "Виноградники" -> "Видеоразбор MAD MAKS рассматривает позиции для обоих респаунов и разных классов техники."
        else -> "Используй здания и рельеф для смены позиции. Не отделяйся от союзников на фланге."
    }
    val priority = when {
        hp <= 20f -> "Критический запас прочности: прекрати размен HP. Уйди за надёжное укрытие, сохрани танк для поздней стадии и стреляй только без ответного урона."
        enemyAdvantage && !alliesNearby -> "Противник численно сильнее, а поддержки рядом нет: не принимай бой в одиночку. Отступи к союзникам и сократи число направлений, с которых по тебе могут стрелять."
        flankLost -> "Фланг проигрывается: заранее отходи на следующую линию обороны. Не пытайся удержать позицию ценой гарантированного окружения."
        hp <= 45f -> "Прочности мало: играй от перезарядки противника и укрытий. Не принимай размен один к одному, если он не даёт решающего преимущества."
        !alliesNearby -> "Ты оторвался от команды: проверь мини-карту и сблизься с союзниками. Изолированная позиция опасна даже при преимуществе по HP."
        else -> "Сохраняй поддержку союзников, проверяй мини-карту после каждого выстрела и меняй позицию, если направление перестало приносить пользу."
    }
    val roleHint = when (role) {
        "Тяжёлый" -> "Роль: первая линия и размен от брони/укрытий. Не подставляй борта и не оставайся один против нескольких стволов."
        "Средний" -> "Роль: поддержка и смена фланга. Наказывай противника, который занят союзником; не начинай одиночный пуш."
        "Лёгкий" -> "Роль: разведка и контроль информации. Не стой на открытом месте ради урона; после обнаружения меняй позицию."
        else -> "Роль: огневая поддержка. Держи дистанцию и пути отхода, не позволяй противнику безопасно сократить дистанцию."
    }
    Column(Modifier.fillMaxSize()) {
        Text("ТАКТИЧЕСКИЙ ЦЕНТР", color=Accent, fontSize=10.sp, fontWeight=FontWeight.Bold)
        Text("Сценарный помощник", color=MainText, fontSize=22.sp, fontWeight=FontWeight.Bold)
        Text("Выбери условия боя — рекомендации пересчитываются сразу.", color=Secondary, fontSize=11.sp)
        LazyColumn(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item {
                Text("КАРТА", color=Accent, fontSize=10.sp)
                maps.chunked(2).forEach { pair -> Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    pair.forEach { m -> FilterChip(selected=map==m,onClick={map=m},label={Text(m,fontSize=10.sp)}) }
                } }
            }
            item {
                Text("КЛАСС ТАНКА", color=Accent, fontSize=10.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    listOf("Лёгкий","Средний","Тяжёлый","ПТ-САУ").forEach { t -> FilterChip(selected=role==t,onClick={role=t},label={Text(t,fontSize=10.sp)}) }
                }
            }
            item {
                Text("СТАДИЯ БОЯ", color=Accent, fontSize=10.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    listOf("Начало","Середина","Конец").forEach { p -> FilterChip(selected=phase==p,onClick={phase=p},label={Text(p,fontSize=10.sp)}) }
                }
                Text("ТВОЯ ПРОЧНОСТЬ: ${hp.toInt()}%", color=MainText, fontSize=11.sp)
                Slider(value=hp,onValueChange={hp=it},valueRange=1f..100f)
            }
            item {
                Text("ОБСТАНОВКА", color=Accent, fontSize=10.sp)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=enemyAdvantage,onCheckedChange={enemyAdvantage=it})
                    Text("У противника численное преимущество", color=MainText, fontSize=11.sp)
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=alliesNearby,onCheckedChange={alliesNearby=it})
                    Text("Рядом есть союзники", color=MainText, fontSize=11.sp)
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(checked=flankLost,onCheckedChange={flankLost=it})
                    Text("Мой фланг теряется", color=MainText, fontSize=11.sp)
                }
            }
            item {
                Card(colors=CardDefaults.cardColors(containerColor=Panel)) {
                    Column(Modifier.padding(14.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("ПРИОРИТЕТНОЕ ДЕЙСТВИЕ", color=Accent, fontWeight=FontWeight.Bold, fontSize=11.sp)
                        Text(priority, color=MainText, fontSize=14.sp)
                        Divider(color=Secondary.copy(alpha=0.25f))
                        Text("РОЛЬ ТАНКА", color=Accent, fontWeight=FontWeight.Bold, fontSize=11.sp)
                        Text(roleHint, color=MainText, fontSize=12.sp)
                        Divider(color=Secondary.copy(alpha=0.25f))
                        Text("ОСОБЕННОСТИ КАРТЫ", color=Accent, fontWeight=FontWeight.Bold, fontSize=11.sp)
                        Text(mapHint, color=MainText, fontSize=12.sp)
if (map == "Балтийский щит") {
    Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=lIMqm1LJIYU"))) }) { Text("Видеоразбор MAD MAKS") }
}
if (map == "Виноградники") {
    Button(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=TUEDO4P7Uro"))) }) { Text("Видеоразбор MAD MAKS") }
}
                        Text("Стадия боя: $phase. Это набор тактических правил, а не анализ текущего матча или серверных данных.", color=Secondary, fontSize=10.sp)
                    }
                }
            }
        }
    }
}

@Composable private fun StatsScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("blitz_stats", 0) }
    var damage by remember { mutableStateOf("") }
    var kills by remember { mutableStateOf("0") }
    var tank by remember { mutableStateOf("ИС-7") }
    var victory by remember { mutableStateOf(true) }
    var survived by remember { mutableStateOf(true) }
    var revision by remember { mutableIntStateOf(0) }
    val tanks = listOf("ИС-7", "E 100", "Объект 140", "Leopard 1", "T110E5", "Другой")
    val records = remember(revision) {
        prefs.getString("records", "").orEmpty().split(";").filter { it.isNotBlank() }.mapNotNull { row ->
            val p = row.split(",")
            runCatching {
                when (p.size) {
                    3 -> BattleRecord(p[0].toInt(), p[1]=="1", p[2]=="1", 0, "Не указан")
                    5 -> BattleRecord(p[0].toInt(), p[1]=="1", p[2]=="1", p[3].toInt(), p[4])
                    else -> null
                }
            }.getOrNull()
        }
    }
    val count = records.size
    val wins = records.count { it.victory }
    val avgDamage = if (count==0) 0 else records.sumOf { it.damage } / count
    val avgKills = if (count==0) 0.0 else records.sumOf { it.kills }.toDouble() / count
    val winRate = if (count==0) 0 else wins * 100 / count
    val survival = if (count==0) 0 else records.count { it.survived } * 100 / count
    Column(Modifier.fillMaxSize()) {
        Text("СТАТИСТИКА ИГРОКА", color=Accent, fontSize=10.sp, fontWeight=FontWeight.Bold)
        Text("Журнал боёв", color=MainText, fontSize=22.sp, fontWeight=FontWeight.Bold)
        LazyColumn(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item {
                Card(colors=CardDefaults.cardColors(containerColor=Panel)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text("СВОДКА", color=Accent, fontWeight=FontWeight.Bold, fontSize=10.sp)
                        Text("Боёв: $count  ·  Побед: $wins  ·  Винрейт: $winRate%", color=MainText)
                        Text("Средний урон: $avgDamage  ·  Средние фраги: ${"%.2f".format(avgKills)}", color=MainText)
                        Text("Выживаемость: $survival%", color=MainText)
                    }
                }
            }
            item {
                Text("ДОБАВИТЬ БОЙ", color=Accent, fontWeight=FontWeight.Bold, fontSize=11.sp)
                Text("ТАНК", color=Secondary, fontSize=10.sp)
                tanks.chunked(3).forEach { row -> Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    row.forEach { t -> FilterChip(selected=tank==t,onClick={tank=t},label={Text(t,fontSize=10.sp)}) }
                } }
                OutlinedTextField(value=damage,onValueChange={damage=it.filter(Char::isDigit).take(5)},modifier=Modifier.fillMaxWidth(),label={Text("Нанесённый урон")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
                OutlinedTextField(value=kills,onValueChange={kills=it.filter(Char::isDigit).take(2)},modifier=Modifier.fillMaxWidth(),label={Text("Уничтожено танков")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
                Row {
                    FilterChip(selected=victory,onClick={victory=true},label={Text("Победа")})
                    FilterChip(selected=!victory,onClick={victory=false},label={Text("Поражение")})
                    FilterChip(selected=survived,onClick={survived=true},label={Text("Выжил")})
                    FilterChip(selected=!survived,onClick={survived=false},label={Text("Уничтожен")})
                }
                Button(onClick={
                    val d=damage.toIntOrNull(); val k=kills.toIntOrNull()
                    if(d!=null && k!=null) {
                        val row=listOf(d.toString(),if(victory)"1" else "0",if(survived)"1" else "0",k.toString(),tank.replace(","," ")).joinToString(",")
                        val old=prefs.getString("records","").orEmpty()
                        prefs.edit().putString("records",if(old.isBlank()) row else "$old;$row").apply()
                        revision++; damage=""; kills="0"
                    }
                },enabled=damage.toIntOrNull()!=null && kills.toIntOrNull()!=null,modifier=Modifier.fillMaxWidth()) { Text("Сохранить бой") }
            }
            item {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("ПОСЛЕДНИЕ БОИ", color=MainText, fontWeight=FontWeight.Bold, modifier=Modifier.weight(1f))
                    TextButton(onClick={prefs.edit().remove("records").apply();revision++},enabled=count>0) { Text("Очистить") }
                }
            }
            items(records.takeLast(50).reversed()) { b ->
                Card(colors=CardDefaults.cardColors(containerColor=Panel)) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(if(b.victory)"ПОБЕДА" else "ПОРАЖЕНИЕ", color=if(b.victory)Accent else Color(0xFFFF8A80), fontWeight=FontWeight.Bold, modifier=Modifier.weight(1f), fontSize=11.sp)
                            Text(b.tank, color=Secondary, fontSize=10.sp)
                        }
                        Text("Урон: ${b.damage}  ·  Фраги: ${b.kills}  ·  ${if(b.survived)"выжил" else "уничтожен"}", color=MainText, fontSize=11.sp)
                    }
                }
            }
        }
    }
}
@Composable private fun TanksScreen() {
 val context = LocalContext.current
 val catalog = remember(context) { runCatching { ClientTankCatalog.load(context) }.getOrDefault(emptyList()) }
 var query by remember { mutableStateOf("") }
 var tier by remember { mutableIntStateOf(0) }
 val filtered = remember(catalog, query, tier) {
  catalog.filter { tank ->
   (tier == 0 || tank.tier == tier) &&
   (tank.displayName.contains(query, true) || tank.nationName.contains(query, true) || tank.internalName.contains(query, true))
  }
 }
 Column(Modifier.fillMaxSize()) {
  Text("СПРАВОЧНИК ТЕХНИКИ",color=Accent,fontSize=10.sp,fontWeight=FontWeight.Bold)
  Text("Танки из клиента Lesta",color=MainText,fontSize=22.sp,fontWeight=FontWeight.Bold)
  Text("Клиент ${ClientTankCatalog.CLIENT_VERSION} · записей: ${catalog.size}",color=Secondary,fontSize=10.sp)
  OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),placeholder={Text("Поиск по названию или нации")},singleLine=true)
  Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
   listOf(0,5,6,7,8,9,10).forEach { t -> FilterChip(selected=tier==t,onClick={tier=t},label={Text(if(t==0)"Все" else "Ур. $t",fontSize=9.sp)}) }
  }
  if (catalog.isEmpty()) {
   Text("Каталог ещё не встроен в эту сборку. Проверь обновление приложения.",color=Color(0xFFFFC56B),fontSize=12.sp)
  } else {
   Text("Найдено: ${filtered.size}",color=Secondary,fontSize=10.sp)
   LazyColumn {
    items(filtered, key={it.id}) { tank ->
     Card(Modifier.fillMaxWidth().padding(vertical=3.dp),colors=CardDefaults.cardColors(containerColor=Panel)) {
      Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
       Text(tank.displayName,color=MainText,fontWeight=FontWeight.Bold)
       Text("${tank.nationName} · ${tank.className} · уровень ${tank.tier}",color=Secondary,fontSize=11.sp)
       Text("Броневых зон корпуса: ${tank.hullArmor.size} · башен: ${tank.turrets.size}",color=Accent,fontSize=10.sp)
      }
     }
    }
   }
  }
  Text("Источник: игровые XML-списки и описания техники. Названия пока внутренние; локализация будет подключена отдельно.",color=Secondary,fontSize=10.sp)
 }
}

@Composable private fun ArmorInspectorScreen() {
    var tank by remember { mutableStateOf(BlitzTankCatalog.seed.first()) }
    var plate by remember { mutableStateOf("Лоб корпуса") }
    var thickness by remember { mutableStateOf("120") }
    var screenThickness by remember { mutableStateOf("0") }
    var screenGap by remember { mutableStateOf("0") }
    var angle by remember { mutableFloatStateOf(30f) }
    var penetration by remember { mutableStateOf("220") }
    var caliber by remember { mutableStateOf("100") }
    var shell by remember { mutableStateOf(ShellKind.AP) }
    val plateThickness = thickness.toDoubleOrNull()
    val pen = penetration.toDoubleOrNull()
    val cal = caliber.toDoubleOrNull()
    val result = if (plateThickness != null && pen != null && cal != null && plateThickness > 0 && pen > 0 && cal > 0) {
        runCatching {
            BlitzArmorEngine.calculate(
                ShellProfile("Выбранный снаряд", shell, pen, cal),
                ArmorPlate(plate, plateThickness, angle.toDouble(), screenThickness.toDoubleOrNull() ?: 0.0, screenGap.toDoubleOrNull() ?: 0.0)
            )
        }.getOrNull()
    } else null

    Column(Modifier.fillMaxSize()) {
        Text("BLITZ AI / ARMOR INSPECTOR", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text("Инспектор брони", color = MainText, fontSize = 23.sp, fontWeight = FontWeight.Bold)
        Text("Расчётное ядро · Tanks Blitz ${BlitzArmorEngine.mechanicsVersion()}", color = Secondary, fontSize = 11.sp)
        Text("3D-схема · вращай модель пальцем", color = Accent, fontSize = 10.sp)
        AndroidView(factory = { context -> Armor3DView(context) }, update = { it.setSelectedPlate(plate) }, modifier = Modifier.fillMaxWidth().height(205.dp))
        Text("Схематичная геометрия, не игровая модель конкретного танка.", color = Secondary, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("ТАНК-ЦЕЛЬ", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                BlitzTankCatalog.seed.forEach { item ->
                    FilterChip(selected = tank.id == item.id, onClick = { tank = item }, label = { Text(item.name) })
                }
                Text("В каталоге пока демонстрационные записи. Это не полный список 723 машин.", color = Secondary, fontSize = 10.sp)
            }
            item {
                Text("БРОНЕВОЙ ЛИСТ", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("Лоб корпуса", "Борт", "Корма", "Башня", "Крыша").forEach {
                        FilterChip(selected = plate == it, onClick = { plate = it }, label = { Text(it, fontSize = 10.sp) })
                    }
                }
                OutlinedTextField(value = thickness, onValueChange = { thickness = it.filter { ch -> ch.isDigit() }.take(3) }, label = { Text("Толщина листа, мм") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Text("Угол встречи: ${angle.toInt()}°", color = MainText)
                Slider(value = angle, onValueChange = { angle = it }, valueRange = 0f..89f)
                OutlinedTextField(value = screenThickness, onValueChange = { screenThickness = it.filter { ch -> ch.isDigit() }.take(3) }, label = { Text("Толщина экрана/гусеницы, мм (0 если нет)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = screenGap, onValueChange = { screenGap = it.filter { ch -> ch.isDigit() }.take(3) }, label = { Text("Зазор до основной брони, см") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
            item {
                Text("АТАКУЮЩИЙ СНАРЯД", color = Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(ShellKind.AP, ShellKind.APCR, ShellKind.HEAT, ShellKind.HE).forEach {
                        FilterChip(selected = shell == it, onClick = { shell = it }, label = { Text(it.name) })
                    }
                }
                OutlinedTextField(value = penetration, onValueChange = { penetration = it.filter { ch -> ch.isDigit() }.take(3) }, label = { Text("Номинальное пробитие, мм") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(value = caliber, onValueChange = { caliber = it.filter { ch -> ch.isDigit() }.take(3) }, label = { Text("Калибр, мм") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text("РЕЗУЛЬТАТ МОДЕЛИ", color = Accent, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        if (result == null) {
                            Text("Введи корректные числовые параметры.", color = Secondary)
                        } else {
                            Text(result.result, color = if (result.estimatedChancePercent >= 70) Accent else Color(0xFFFFC56B), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("Приведённая броня: ${"%.1f".format(result.effectiveArmorMm)} мм", color = MainText)
                            Text("Диапазон пробития: ${result.minimumPenetrationMm.toInt()}–${result.maximumPenetrationMm.toInt()} мм", color = MainText)
                            Text("Расчётная вероятность: ${result.estimatedChancePercent}%", color = MainText)
                            result.notes.forEach { Text("• $it", color = Secondary, fontSize = 10.sp) }
                        }
                    }
                }
                Text("Важно: это инженерная оценка по введённым параметрам, а не подтверждённая копия серверного движка. Геометрия листов, расстояние до экранов, типы боеприпасов и особые механики танков пока не загружены.", color = Secondary, fontSize = 10.sp)
            }
        }
    }
}
