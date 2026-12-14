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


@Composable private fun TacticsScreen() {
 var map by remember { mutableStateOf("Малиновка") }
 var role by remember { mutableStateOf("Тяжёлый") }
 val maps = listOf("Малиновка","Энск","Рудники","Песчаная река","Миддлбург")
 val advice = when(map + role) {
 "МалиновкаТяжёлый" -> "Не пересекай открытое поле один. Играй с группой от укрытий и рельефа."
 "МалиновкаСредний" -> "Борись за холм вместе с союзниками, сохраняй путь отхода и контролируй мини-карту."
 "МалиновкаЛёгкий" -> "Собирай раннюю информацию с безопасного маршрута, не стой на гребне под огнём."
 "ЭнскТяжёлый" -> "Танкуй за углами, выезжай на выстрел и откатывайся. Не открывайся нескольким стволам."
 "ЭнскСредний" -> "Поддерживай тяжёлых и наказывай борта, не заезжай первым в узкий коридор."
 "РудникиСредний" -> "Борись за центральную высоту, но не оставайся без поддержки союзников."
 else -> "Используй рельеф и укрытия, действуй рядом с союзниками. Меняй позицию, если направление проиграно."
 }
 Column(Modifier.fillMaxSize()) {
  Text("ТАКТИЧЕСКИЙ ЦЕНТР", color=Accent, fontSize=10.sp, fontWeight=FontWeight.Bold)
  Text("Карта и класс танка", color=MainText, fontSize=22.sp, fontWeight=FontWeight.Bold)
  Text("КАРТА", color=Secondary, fontSize=10.sp)
  maps.forEach { m -> FilterChip(selected=map==m,onClick={map=m},label={Text(m)}) }
  Spacer(Modifier.height(8.dp)); Text("КЛАСС", color=Secondary, fontSize=10.sp)
  Row { listOf("Лёгкий","Средний","Тяжёлый","ПТ-САУ").forEach { t -> FilterChip(selected=role==t,onClick={role=t},label={Text(t,fontSize=10.sp)}) } }
  Card(colors=CardDefaults.cardColors(containerColor=Panel)) { Text(advice,Modifier.padding(14.dp),color=MainText) }
  Text("Базовые рекомендации. Учитывай сторону появления, составы команд и ход боя.",color=Secondary,fontSize=10.sp)
 }
}
@Composable private fun StatsScreen() {
 val context=LocalContext.current
 val prefs=remember { context.getSharedPreferences("blitz_stats",0) }
 var damage by remember { mutableStateOf("") }
 var victory by remember { mutableStateOf(true) }
 var survived by remember { mutableStateOf(true) }
 var revision by remember { mutableIntStateOf(0) }
 val records=remember(revision) { prefs.getString("records","").orEmpty().split(";").filter{it.isNotBlank()}.mapNotNull { row -> val p=row.split(","); if(p.size!=3) null else runCatching { Triple(p[0].toInt(),p[1]=="1",p[2]=="1") }.getOrNull() } }
 val count=records.size; val wins=records.count{it.second}; val avg=if(count==0) 0 else records.sumOf{it.first}/count
 Column(Modifier.fillMaxSize()) {
  Text("СТАТИСТИКА ИГРОКА",color=Accent,fontSize=10.sp,fontWeight=FontWeight.Bold)
  Text("Результаты боёв",color=MainText,fontSize=22.sp,fontWeight=FontWeight.Bold)
  Text("Бои: " + count + " · Победы: " + wins + " · Винрейт: " + (if(count==0) 0 else wins*100/count) + "%",color=MainText)
  Text("Средний урон: " + avg + " · Выживаемость: " + (if(count==0) 0 else records.count{it.third}*100/count) + "%",color=MainText)
  Spacer(Modifier.height(12.dp)); Text("ДОБАВИТЬ БОЙ",color=Accent,fontWeight=FontWeight.Bold,fontSize=11.sp)
  OutlinedTextField(value=damage,onValueChange={damage=it.filter{ch->ch.isDigit()}.take(5)},modifier=Modifier.fillMaxWidth(),label={Text("Нанесённый урон")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true)
  Row { FilterChip(selected=victory,onClick={victory=true},label={Text("Победа")}); FilterChip(selected=!victory,onClick={victory=false},label={Text("Поражение")}); FilterChip(selected=survived,onClick={survived=!survived},label={Text(if(survived) "Выжил" else "Уничтожен")}) }
  Button(onClick={val d=damage.toIntOrNull(); if(d!=null){val old=prefs.getString("records","").orEmpty();val row=d.toString()+","+(if(victory)"1" else "0")+","+(if(survived)"1" else "0");prefs.edit().putString("records",if(old.isBlank()) row else old+";"+row).apply();revision++;damage=""}},enabled=damage.toIntOrNull()!=null,modifier=Modifier.fillMaxWidth()){Text("Сохранить бой")}
  Row(verticalAlignment=Alignment.CenterVertically){Text("Последние бои",color=MainText,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f));TextButton(onClick={prefs.edit().remove("records").apply();revision++},enabled=count>0){Text("Сбросить")}}
  LazyColumn(Modifier.weight(1f)){items(records.takeLast(30).reversed()){b->Row(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically){Text(if(b.second)"ПОБЕДА" else "ПОРАЖЕНИЕ",color=if(b.second)Accent else Color(0xFFFF8A80),modifier=Modifier.weight(1f),fontSize=11.sp);Text("Урон: "+b.first+" · "+(if(b.third)"выжил" else "уничтожен"),color=Secondary,fontSize=11.sp)};HorizontalDivider(color=Panel)}}
 }
}
@Composable private fun TanksScreen() {
 val names = listOf("ИС-7 · СССР · тяжёлый","Объект 268 · СССР · ПТ-САУ","Т-62А · СССР · средний","E 100 · Германия · тяжёлый","Maus · Германия · тяжёлый","Leopard 1 · Германия · средний","T110E5 · США · тяжёлый","Sheridan · США · лёгкий","AMX 50 B · Франция · тяжёлый","Bat.-Châtillon 25 t · Франция · средний","STB-1 · Япония · средний","Progetto 65 · Италия · средний","Kranvagn · Швеция · тяжёлый","Strv 103B · Швеция · ПТ-САУ","WZ-111 5A · Китай · тяжёлый","121 · Китай · средний","Объект 140 · СССР · средний","Grille 15 · Германия · ПТ-САУ","FV4005 · Великобритания · ПТ-САУ","M48 Patton · США · средний")
 var query by remember { mutableStateOf("") }
 Column(Modifier.fillMaxSize()) {
  Text("СПРАВОЧНИК ТЕХНИКИ",color=Accent,fontSize=10.sp,fontWeight=FontWeight.Bold)
  Text("Танки X уровня",color=MainText,fontSize=22.sp,fontWeight=FontWeight.Bold)
  OutlinedTextField(value=query,onValueChange={query=it},modifier=Modifier.fillMaxWidth(),placeholder={Text("Поиск по названию или нации")},singleLine=true)
  LazyColumn { items(names.filter { it.contains(query,true) }) { name -> Card(Modifier.fillMaxWidth().padding(vertical=3.dp),colors=CardDefaults.cardColors(containerColor=Panel)) { Text(name,Modifier.padding(12.dp),color=MainText) } } }
  Text("Это стартовый список техники. Точные ТТХ добавим отдельным проверенным справочником: характеристики меняются с обновлениями.",color=Secondary,fontSize=10.sp)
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
