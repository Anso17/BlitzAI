
package com.blitzai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF0B100E)
private val Panel = Color(0xFF17201B)
private val Accent = Color(0xFFA6D34F)
private val Secondary = Color(0xFF91A096)
private val MainText = Color(0xFFF0F4EF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { BlitzAiApp() }
    }
}

private enum class Section(val title: String, val symbol: String) {
    HOME("Главная", "⌂"),
    COACH("ИИ-тренер", "✦"),
    TACTICS("Тактика", "⌖"),
    STATS("Статистика", "▥"),
    TANKS("Танки", "▣")
}

@Composable
fun BlitzAiApp() {
    var selected by remember { mutableStateOf(Section.HOME) }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Bg,
            surface = Panel,
            onBackground = MainText,
            onSurface = MainText
        )
    ) {
        Column(Modifier.fillMaxSize().background(Bg)) {
            Column(
                Modifier.weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("BLITZ", color = Accent, fontSize = 27.sp,
                        fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                    Spacer(Modifier.width(7.dp))
                    Text("AI", color = MainText, fontSize = 27.sp,
                        fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    Text("v0.1.0  •  ALPHA", color = Secondary, fontSize = 10.sp)
                }
                Spacer(Modifier.height(28.dp))
                when (selected) {
                    Section.HOME -> HomeScreen()
                    Section.COACH -> CoachScreen()
                    Section.TACTICS -> PlaceholderScreen(
                        "Тактический центр",
                        "Здесь появятся карты, направления атаки, позиции и разбор боевых ситуаций."
                    )
                    Section.STATS -> PlaceholderScreen(
                        "Статистика игрока",
                        "Здесь появятся процент побед, средний урон, динамика результатов и эффективность по танкам."
                    )
                    Section.TANKS -> PlaceholderScreen(
                        "База танков",
                        "Здесь будут характеристики машин, броня, орудия, пробитие и рекомендации по оборудованию."
                    )
                }
            }
            NavigationBar(
                containerColor = Panel,
                contentColor = MainText,
                windowInsets = WindowInsets.navigationBars
            ) {
                Section.entries.forEach { section ->
                    NavigationBarItem(
                        selected = selected == section,
                        onClick = { selected = section },
                        icon = { Text(section.symbol, fontSize = 19.sp) },
                        label = { Text(section.title, fontSize = 9.sp, maxLines = 1) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Accent,
                            selectedTextColor = Accent,
                            indicatorColor = Color(0xFF293622),
                            unselectedIconColor = Secondary,
                            unselectedTextColor = Secondary
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeScreen() {
    Eyebrow("БОЕВОЙ ЦЕНТР")
    Spacer(Modifier.height(8.dp))
    Text("Добро пожаловать.", color = MainText, fontSize = 25.sp,
        fontWeight = FontWeight.Bold)
    Text("Твой персональный помощник в Blitz.", color = Secondary, fontSize = 13.sp)
    Spacer(Modifier.height(24.dp))

    Column(
        Modifier.fillMaxWidth().background(
            Panel, RoundedCornerShape(18.dp)
        ).padding(20.dp)
    ) {
        Text("BLITZ AI COACH", color = Accent, fontSize = 11.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(12.dp))
        Text("Стань сильнее\nв каждом бою.", color = MainText,
            fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Text("Анализируй. Учись. Побеждай.", color = Secondary, fontSize = 13.sp)
    }

    Spacer(Modifier.height(24.dp))
    SectionHeading("МОИ ПОКАЗАТЕЛИ", "Подключение статистики — следующий этап")
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatCard("ПОБЕДЫ", "—", Modifier.weight(1f))
        StatCard("СРЕДНИЙ УРОН", "—", Modifier.weight(1f))
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatCard("БОИ", "—", Modifier.weight(1f))
        StatCard("РЕЙТИНГ", "—", Modifier.weight(1f))
    }

    Spacer(Modifier.height(24.dp))
    SectionHeading("ВОЗМОЖНОСТИ", null)
    Spacer(Modifier.height(12.dp))
    FeatureCard("✦", "ИИ-тренер", "Разбор боёв и персональные советы")
    FeatureCard("⌖", "Тактический помощник", "Позиции и решения на карте")
    FeatureCard("▣", "База танков", "Броня, орудия и оборудование")
    FeatureCard("▥", "Аналитика", "История результатов и слабые стороны")
    Spacer(Modifier.height(12.dp))
    Text("BLITZ AI  •  DEVELOPMENT BUILD", color = Secondary, fontSize = 10.sp)
}

@Composable
private fun CoachScreen() {
    Eyebrow("ПЕРСОНАЛЬНЫЙ АНАЛИЗ")
    Spacer(Modifier.height(8.dp))
    Text("ИИ-тренер", color = MainText, fontSize = 27.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text(
        "Помощник будет разбирать игровые ситуации, объяснять ошибки и предлагать, что улучшить.",
        color = Secondary, fontSize = 14.sp, lineHeight = 21.sp
    )
    Spacer(Modifier.height(20.dp))
    InfoCard("АНАЛИЗ СКРИНШОТА",
        "Загрузка изображения и распознавание ситуации появятся после подключения модели компьютерного зрения.")
    InfoCard("РАЗБОР РЕПЛЕЯ",
        "Подготовим импорт реплеев и извлечение событий боя. Поддержка форматов будет проверяться на реальных файлах.")
    InfoCard("ПЕРСОНАЛЬНЫЙ ПЛАН",
        "На основе истории боёв тренер сможет находить повторяющиеся ошибки и предлагать упражнения.")
    StatusPill("ИИ-МОДУЛЬ ЕЩЁ НЕ ПОДКЛЮЧЁН")
}

@Composable
private fun PlaceholderScreen(title: String, description: String) {
    Eyebrow("BLITZ AI / MODULE")
    Spacer(Modifier.height(9.dp))
    Text(title, color = MainText, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(18.dp))
    InfoCard("РАЗДЕЛ В РАЗРАБОТКЕ", description)
    StatusPill("ПОДГОТОВЛЕН К РАСШИРЕНИЮ")
}

@Composable
private fun Eyebrow(text: String) {
    Text(text, color = Accent, fontSize = 10.sp,
        fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
}

@Composable
private fun SectionHeading(title: String, subtitle: String?) {
    Text(title, color = MainText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    if (subtitle != null) {
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = Secondary, fontSize = 10.sp)
    }
}

@Composable
private fun StatCard(title: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.background(Panel, RoundedCornerShape(14.dp)).padding(15.dp)
    ) {
        Text(title, color = Secondary, fontSize = 9.sp, letterSpacing = 0.5.sp)
        Spacer(Modifier.height(8.dp))
        Text(value, color = Accent, fontSize = 25.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun FeatureCard(icon: String, title: String, description: String) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 9.dp)
            .background(Panel, RoundedCornerShape(13.dp)).padding(15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, color = Accent, fontSize = 23.sp)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, color = MainText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            Text(description, color = Secondary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun InfoCard(title: String, description: String) {
    Column(
        Modifier.fillMaxWidth().padding(bottom = 12.dp)
            .background(Panel, RoundedCornerShape(14.dp)).padding(17.dp)
    ) {
        Text(title, color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(description, color = Secondary, fontSize = 13.sp, lineHeight = 20.sp)
    }
}

@Composable
private fun StatusPill(text: String) {
    Surface(color = Color(0xFF263322), shape = RoundedCornerShape(30.dp)) {
        Text(text, Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}
