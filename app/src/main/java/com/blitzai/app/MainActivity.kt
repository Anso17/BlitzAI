package com.blitzai.app

import android.app.Application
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    STATS("Статистика", "▥"), TANKS("Танки", "▣")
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
                            "Ты Blitz AI — русскоязычный тренер по World of Tanks Blitz. " +
                            "Давай практичные, конкретные советы по позиционированию, броне, " +
                            "пробитию, мини-карте и принятию решений. Не выдумывай характеристики " +
                            "танков, если не уверен; отмечай неопределённость."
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
                conversation!!.sendMessageStream(prompt).collect { chunk ->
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
                    Text("v0.3.0 · LOCAL AI", color = Secondary, fontSize = 9.sp)
                }
                Spacer(Modifier.height(14.dp))
                when (selected) {
                    Section.HOME -> HomeScreen(onCoach = { selected = Section.COACH })
                    Section.COACH -> CoachScreen()
                    Section.TACTICS -> SimpleScreen("Тактический центр", "Следующим этапом добавим карты, позиции и сценарии боя.")
                    Section.STATS -> SimpleScreen("Статистика игрока", "Следующим этапом добавим ручной ввод и импорт результатов боёв.")
                    Section.TANKS -> SimpleScreen("База танков", "Следующим этапом добавим характеристики машин, броню и орудия.")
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
