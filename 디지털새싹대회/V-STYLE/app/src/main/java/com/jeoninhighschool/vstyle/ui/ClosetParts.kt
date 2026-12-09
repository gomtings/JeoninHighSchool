package com.jeoninhighschool.vstyle.ui

import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.foundation.BorderStroke
import android.app.Activity
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import com.jeoninhighschool.vstyle.ai.ColorTone
import com.jeoninhighschool.vstyle.ai.ClosetQueryParser
import com.jeoninhighschool.vstyle.ai.ClothingProfile
import com.jeoninhighschool.vstyle.ai.FashionRules
import kotlinx.coroutines.launch
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette

private class SeasonOption(
    val value: String,
    val label: String,
    val soft: Color,
    val text: Color,
    val accent: Color
)

private val SeasonOptions = listOf(
    SeasonOption("봄/가을", "🍂 봄 · 가을", Accent.AmberBg, Accent.AmberDark, Color(0xFFF59E0B)),
    SeasonOption("여름", "☀️ 여름", Color(0xFFF0F9FF), Color(0xFF082F49), Color(0xFF7DD3FC)),
    SeasonOption("겨울", "❄️ 겨울", Color(0xFFEEF2FF), Color(0xFF1E1B4B), Color(0xFFA5B4FC)),
    SeasonOption("사계절", "🌿 사계절", Accent.EmeraldBg, Accent.EmeraldDark, Color(0xFF6EE7B7))
)
private val BlueAction = Color(0xFF2563EB)
private val AmberAction = Color(0xFFF59E0B)

/** index.html 옷장 상단: 홈으로 / 내 옷장 N벌 / 옷 등록하기 · 정보 수정하기 */
@Composable
fun ClosetHeader(
    count: Int,
    onBack: () -> Unit,
    onRegister: () -> Unit,
    onEdit: () -> Unit
) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ScreenHeader(title = "내 옷장", onBack = onBack) {
            Pill("${count}벌", p.textMain, p.bg)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile(
                emoji = "➕", title = "옷 등록하기", sub = "촬영 · AI 인식",
                container = BlueAction, content = Color.White, subColor = Color(0xFFDBEAFE),
                onClick = onRegister
            )
            ActionTile(
                emoji = "✏️", title = "정보 수정하기", sub = "이름 · 계절 변경",
                container = AmberAction, content = Color.Black, subColor = Accent.AmberDark,
                onClick = onEdit
            )
        }
    }
}

@Composable
private fun RowScope.ActionTile(
    emoji: String,
    title: String,
    sub: String,
    container: Color,
    content: Color,
    subColor: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 105.dp),
        shape = RoundedCornerShape(24.dp),
        color = container,
        contentColor = content
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            IconBox(emoji, content.copy(alpha = 0.18f), size = 40.dp)
            Spacer(Modifier.size(10.dp))
            Column {
                Text(title, fontSize = 18.sp, fontWeight = FontWeight.Black)
                Text(sub, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = subColor)
            }
        }
    }
}

private fun categoryEmoji(category: String): String = when (category) {
    "상의" -> "👕"
    "하의" -> "👖"
    "아우터" -> "🧥"
    "원피스" -> "👗"
    "신발" -> "👟"
    "모자" -> "🧢"
    "가방" -> "👜"
    else -> "🧺"
}

/** index.html의 옷 카드: 사진·종류·이름 / 입는 계절 / 색상·특징 / 음성 설명 · 수정하기 */
@Composable
fun ClothingCard(
    item: ClothingItem,
    index: Int,
    selected: Boolean,
    onToggleSelected: () -> Unit,
    onSpeak: () -> Unit,
    onEdit: () -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val stateText = if (selected) "선택됨" else "선택 안 됨"
    StyleCard(
        modifier = Modifier
            .fillMaxWidth()
            // 눌러서 코디에 쓸 옷을 고른다. 화면 읽기 기능이 "선택됨/선택 안 됨"을 알려 준다
            .semantics {
                stateDescription = stateText
                // 토크백의 동작 메뉴에서 바로 고를 수 있게 한다(카드 안 버튼까지 쓸어 넘기지 않아도 된다)
                customActions = listOf(
                    CustomAccessibilityAction("음성 설명") { onSpeak(); true },
                    CustomAccessibilityAction("정보 수정하기") { onEdit(); true }
                )
            }
            .toggleable(
                value = selected,
                role = Role.Checkbox,
                onValueChange = {
                    if (selected) VStyleHaptics.btnRelease(context) else VStyleHaptics.optionSelect(context)
                    onToggleSelected()
                }
            ),
        border = if (selected) Accent.Indigo else p.border,
        borderWidth = if (selected) 3.dp else 2.dp
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                ClothingImageThumbnail(
                    imagePath = item.imagePath,
                    category = item.category,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Pill("${categoryEmoji(item.category)} ${item.category}", p.border, p.textMain)
                        Spacer(Modifier.width(8.dp))
                        Text("#${index + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub)
                        if (selected) {
                            Spacer(Modifier.width(8.dp))
                            Pill("✓ 선택됨", Accent.Indigo, Color.White)
                        }
                    }
                    Spacer(Modifier.size(4.dp))
                    Text(
                        item.label,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = p.textMain,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            InfoBox(
                title = "☀️ 입는 계절",
                // 내가 정한 착용 계절과 AI가 계산한 추천 기온은 서로 다른 정보라 따로 보여 준다
                body = "착용 계절: ${item.season}",
                sub = ClothingProfile.seasonText(item).takeIf { it != item.season }?.let { "AI 추천 기온: $it" },
                container = Accent.AmberBg,
                border = Color(0xFFFDE68A),
                titleColor = Color(0xFF78350F),
                bodyColor = Accent.AmberDark
            )

            InfoBox(
                title = "✨ 옷감 및 재질 특징",
                body = ClothingProfile.materialSummary(item) ?: "소재 정보 없음 (수정하기에서 입력)",
                sub = ClothingProfile.feel(item),
                extra = "색상: ${ColorTone.describe(item.colorTag)}" + (item.tagList.takeIf { it.isNotEmpty() }?.joinToString(" ", prefix = " • ") { "#$it" } ?: ""),
                container = Color(0xFFF4F4F5),
                border = Color(0xFFE4E4E7),
                titleColor = Color(0xFF3F3F46),
                bodyColor = Color(0xFF18181B)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton(
                    "🔊 음성 설명", onSpeak,
                    modifier = Modifier.weight(1f),
                    container = Accent.Indigo, fontSize = 14
                )
                BigButton(
                    "✏️ 수정하기", onEdit,
                    modifier = Modifier.weight(1f),
                    container = Color(0xFFFBBF24), content = Color.Black,
                    border = AmberAction, fontSize = 14
                )
            }
        }
    }
}

@Composable
private fun InfoBox(
    title: String,
    body: String,
    sub: String? = null,
    extra: String? = null,
    container: Color,
    border: Color,
    titleColor: Color,
    bodyColor: Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = container,
        border = BorderStroke(1.dp, border)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 12.sp, fontWeight = FontWeight.Black, color = titleColor, modifier = Modifier.speakAs(title))
            Text(body, fontSize = 14.sp, fontWeight = FontWeight.Black, color = bodyColor)
            if (sub != null) Text(sub, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = bodyColor.copy(alpha = 0.75f))
            if (extra != null) Text(extra, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = bodyColor.copy(alpha = 0.6f))
        }
    }
}

/** 정보를 수정할 옷 고르기 */
@Composable
fun EditPickDialog(
    items: List<ClothingItem>,
    onPick: (ClothingItem) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("수정할 옷 선택", fontWeight = FontWeight.Black) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("정보를 수정할 옷을 터치하세요:", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                items.take(30).forEach { item ->
                    Surface(
                        onClick = { onPick(item) },
                        shape = RoundedCornerShape(16.dp),
                        color = Accent.AmberBg,
                        contentColor = Accent.AmberDark,
                        border = BorderStroke(2.dp, Color(0xFFFCD34D)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("${categoryEmoji(item.category)} ${item.label}", fontSize = 15.sp, fontWeight = FontWeight.Black, modifier = Modifier.speakAs("${item.category} ${item.label}"))
                            Text(item.season, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
    )
}

/** 옷 정보 수정 팝업 (index.html의 "옷 정보 수정" 모달): 이름 · 계절 · 색상/특징 · 삭제 */
@Composable
fun EditClothDialog(
    item: ClothingItem,
    onSave: (ClothingItem) -> Unit,
    onDelete: () -> Unit,
    speak: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalPalette.current
    var showLabelScan by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf(item.label) }
    var season by remember { mutableStateOf(item.season) }
    // 색상과 스타일 태그를 "베이지, 무지, 면" 한 줄로 보여 주고, 저장할 때 첫 항목을 색상으로 나눈다
    var traits by remember { mutableStateOf((listOf(item.colorTag) + item.tagList).joinToString(", ")) }
    var material by remember { mutableStateOf(item.material) }

    // 목록에 없는 계절 값도 그대로 보존하도록 선택지에 추가한다
    val options = if (SeasonOptions.any { it.value == season }) {
        SeasonOptions
    } else {
        SeasonOptions + SeasonOption(season, season, Accent.EmeraldBg, Accent.EmeraldDark, Accent.Emerald)
    }

    val voice = rememberVoiceInput()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(24.dp),
            color = p.card,
            contentColor = p.textMain,
            border = BorderStroke(2.dp, p.textMain)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 헤더
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBox("✏️", Color(0xFFFEF3C7), size = 34.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("옷 정보 수정", fontSize = 18.sp, fontWeight = FontWeight.Black)
                    }
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = p.border,
                        modifier = Modifier.minimumInteractiveComponentSize().size(34.dp).semantics { contentDescription = "닫기" }
                    ) {
                        Box(contentAlignment = Alignment.Center) { Text("✕", fontSize = 14.sp, fontWeight = FontWeight.Black, modifier = Modifier.clearAndSetSemantics {}) }
                    }
                }
                HorizontalDivider(color = p.border)

                // 1. 옷 이름
                FieldLabel("옷 이름 / 명칭", "🎙️ 음성 수정", Accent.Blue) {
                    voice("새로운 옷 이름을 말씀하세요") { label = it }
                }
                FieldBox(label, { label = it }, singleLine = true)

                // 2. 계절
                Text("착용 계절", fontSize = 14.sp, fontWeight = FontWeight.Black)
                options.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { opt ->
                            val on = opt.value == season
                            Surface(
                                onClick = { season = opt.value },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = if (on) opt.accent else opt.soft,
                                contentColor = if (on) Color.Black else opt.text,
                                border = BorderStroke(2.dp, if (on) opt.accent else opt.accent.copy(alpha = 0.6f))
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(8.dp)) {
                                    Text(opt.label, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }

                // 3. 옷감 및 재질 (혼용률)
                FieldLabel("옷감 및 재질 (혼용률)", "🎙️ 음성 수정", AmberAction) {
                    voice("옷감과 혼용률을 말씀하세요. 예: 울 팔십 퍼센트 캐시미어 이십 퍼센트") { material = it }
                }
                FieldBox(material, { material = it }, singleLine = false, placeholder = "예: 울 80% + 캐시미어 20%")
                LabelScanButton { showLabelScan = true }

                // 4. 색상 및 특징
                FieldLabel("색상 및 특징 (쉼표로 구분)", "🎙️ 음성 수정", Accent.Blue) {
                    voice("색상과 특징을 말씀하세요") { traits = it }
                }
                FieldBox(traits, { traits = it }, singleLine = false)

                // 하단 버튼: 삭제 / 취소 / 수정 저장
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onDelete,
                        modifier = Modifier
                            .size(52.dp)
                            .semantics { contentDescription = "옷 삭제" },
                        shape = RoundedCornerShape(16.dp),
                        color = Color(0xFFFFF1F2),
                        border = BorderStroke(2.dp, Color(0xFFFDA4AF))
                    ) {
                        Box(contentAlignment = Alignment.Center) { Text("🗑", fontSize = 18.sp, modifier = Modifier.clearAndSetSemantics {}) }
                    }
                    BigButton(
                        "취소", onDismiss,
                        modifier = Modifier.weight(1f),
                        container = Color(0xFFE5E5E5), content = Color(0xFF262626),
                        border = Color(0xFFD4D4D4), fontSize = 14
                    )
                    BigButton(
                        "수정 저장",
                        onClick = {
                            if (label.isNotBlank()) {
                                val parts = traits.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                                onSave(
                                    item.copy(
                                        label = label.trim(),
                                        season = season,
                                        colorTag = parts.firstOrNull() ?: item.colorTag,
                                        tags = parts.drop(1).joinToString(","),
                                        material = material.trim()
                                    )
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                        container = AmberAction, content = Color.Black,
                        border = Color(0xFFD97706), fontSize = 14
                    )
                }
            }
        }
    }

    if (showLabelScan) {
        LabelScanDialog(
            onResult = { result ->
                material = result.text()
                traits = withMaterialTag(traits, result.materialTag())
                showLabelScan = false
            },
            onDismiss = { showLabelScan = false },
            speak = speak
        )
    }
}

/** 라벨 스캔 시작 버튼 */
@Composable
private fun LabelScanButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Accent.EmeraldBg,
        contentColor = Accent.EmeraldDark,
        border = BorderStroke(2.dp, Accent.Emerald)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
            Text("🏷 라벨(혼용률) 촬영해서 자동 입력", fontSize = 13.sp, fontWeight = FontWeight.Black, modifier = Modifier.speakAs("라벨(혼용률) 촬영해서 자동 입력"))
        }
    }
}

/** 라벨에서 읽은 주 소재를 소재 태그로 더한다. 이미 소재 태그가 있으면 그대로 둔다. */
private fun withMaterialTag(traits: String, tag: String?): String {
    if (tag == null) return traits
    val parts = traits.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.any { it in FashionRules.MATERIAL_TAGS }) return traits
    // 첫 항목은 색상이므로, 비어 있으면 기본 색상을 먼저 둔다
    return (parts.ifEmpty { listOf("기본") } + tag).joinToString(", ")
}

@Composable
private fun FieldLabel(title: String, action: String, actionColor: Color, onAction: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Black)
        Text(
            action,
            fontSize = 12.sp,
            fontWeight = FontWeight.Black,
            color = actionColor,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .clickable(onClick = onAction)
                .speakAs(action)
                .padding(vertical = 6.dp)
        )
    }
}

@Composable
private fun FieldBox(value: String, onChange: (String) -> Unit, singleLine: Boolean, placeholder: String? = null) {
    val p = LocalPalette.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        placeholder = placeholder?.let { { Text(it, fontSize = 14.sp, color = LocalPalette.current.textSub) } },
        minLines = if (singleLine) 1 else 3,
        shape = RoundedCornerShape(16.dp),
        textStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Black, color = p.textMain),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = p.bg,
            unfocusedContainerColor = p.bg,
            focusedBorderColor = Color(0xFF0284C7),
            unfocusedBorderColor = p.border
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

/** 시스템 음성 입력 창을 띄워 말한 내용을 onResult로 돌려주는 함수를 만든다. */
@Composable
private fun rememberVoiceInput(): (String, (String) -> Unit) -> Unit {
    var pending by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val text = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && text != null) pending?.invoke(text)
        pending = null
    }
    val context = LocalContext.current
    return { prompt, onResult ->
        pending = onResult
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        }
        try {
            launcher.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "이 기기에서는 음성 입력을 지원하지 않습니다.", Toast.LENGTH_SHORT).show()
            pending = null
        }
    }
}

private val CategoryOptions = listOf("상의", "하의", "아우터", "원피스", "신발", "액세서리")

/**
 * 새 옷 등록 팝업 (index.html의 "새 옷 등록하기" 모달).
 * - 촬영: 카메라 스캔으로 이동한다. 분석 결과는 인식되는 대로 자동 등록된다.
 * - 앨범: 고른 사진을 AI가 분석해 자동 등록한다.
 * - 직접 입력: 이름, 종류, 계절, 색상/특징을 채워 등록한다. 음성으로 한 번에 말해서 채울 수도 있다.
 */
@Composable
fun AddClothDialog(
    onCamera: () -> Unit,
    onAlbum: suspend (Uri) -> Boolean,
    onManual: (label: String, category: String, season: String, colorTag: String, tags: List<String>, material: String) -> Unit,
    speak: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalPalette.current
    var label by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<String?>(null) }
    var season by remember { mutableStateOf("봄/가을") }
    var traits by remember { mutableStateOf("") }
    var material by remember { mutableStateOf("") }
    var showLabelScan by remember { mutableStateOf(false) }
    var analyzing by remember { mutableStateOf(false) }

    val voice = rememberVoiceInput()
    val scope = rememberCoroutineScope()
    val albumPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                analyzing = true
                speak("사진을 분석하고 있습니다. 잠시만 기다려 주세요.")
                val registered = onAlbum(uri)
                analyzing = false
                if (registered) onDismiss()
            }
        }
    }

    Dialog(onDismissRequest = { if (!analyzing) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(24.dp),
            color = p.card,
            contentColor = p.textMain,
            border = BorderStroke(2.dp, p.textMain)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 헤더
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBox("➕", Color(0xFFDBEAFE), size = 34.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("새 옷 등록하기", fontSize = 18.sp, fontWeight = FontWeight.Black)
                    }
                    Surface(
                        onClick = onDismiss,
                        enabled = !analyzing,
                        shape = CircleShape,
                        color = p.border,
                        modifier = Modifier.minimumInteractiveComponentSize().size(34.dp).semantics { contentDescription = "닫기" }
                    ) {
                        Box(contentAlignment = Alignment.Center) { Text("✕", fontSize = 14.sp, fontWeight = FontWeight.Black, modifier = Modifier.clearAndSetSemantics {}) }
                    }
                }
                HorizontalDivider(color = p.border)

                // 사진: 촬영 또는 앨범 (둘 다 AI가 분석해서 자동 등록한다)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = p.bg,
                    border = BorderStroke(2.dp, p.border)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            if (analyzing) "⏳ AI가 사진을 분석하는 중..." else "📷 사진으로 등록하면 AI가 분석해 자동 등록해요",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.speakAs(if (analyzing) "AI가 사진을 분석하는 중입니다" else "사진으로 등록하면 AI가 분석해 자동 등록해요")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton(
                                "📷 촬영하기", onCamera,
                                modifier = Modifier.weight(1f),
                                container = BlueAction, fontSize = 14
                            )
                            BigButton(
                                "🖼️ 앨범 선택",
                                onClick = {
                                    if (!analyzing) {
                                        albumPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics { contentDescription = "앨범 선택. 사진 한 장을 고르면 그 사진 한 장만 분석해요" },
                                container = Accent.Indigo, fontSize = 14
                            )
                        }
                    }
                }

                Text("— 또는 직접 입력 —", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)

                // 1. 옷 이름
                FieldLabel("옷 이름 / 종류", "🎙️ 음성 입력", Accent.Blue) {
                    voice("옷 이름을 말씀하세요") { label = it }
                }
                FieldBox(label, { label = it }, singleLine = true, placeholder = "예: 카키 오버핏 야상 자켓")

                // 종류 (비우면 이름에서 알아낸다)
                Text("옷 종류 (선택 안 하면 이름으로 자동 판단)", fontSize = 13.sp, fontWeight = FontWeight.Black)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CategoryOptions.forEach { option ->
                        val on = category == option
                        Surface(
                            onClick = { category = if (on) null else option },
                            shape = RoundedCornerShape(14.dp),
                            color = if (on) Accent.Blue else p.bg,
                            contentColor = if (on) Color.White else p.textMain,
                            border = BorderStroke(2.dp, if (on) Accent.Blue else p.border)
                        ) {
                            Text(
                                option,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }

                // 2. 계절
                Text("어느 계절에 입나요?", fontSize = 14.sp, fontWeight = FontWeight.Black)
                SeasonOptions.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { opt ->
                            val on = opt.value == season
                            Surface(
                                onClick = { season = opt.value },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                                shape = RoundedCornerShape(16.dp),
                                color = if (on) opt.accent else opt.soft,
                                contentColor = if (on) Color.Black else opt.text,
                                border = BorderStroke(2.dp, if (on) opt.accent else opt.accent.copy(alpha = 0.6f))
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(8.dp)) {
                                    Text(opt.label, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    }
                }

                // 3. 옷감 및 재질
                FieldLabel("옷감 및 재질 특징", "🎙️ 음성 입력", Color(0xFF059669)) {
                    voice("옷감과 혼용률을 말씀하세요") { material = it }
                }
                FieldBox(material, { material = it }, singleLine = false, placeholder = "예: 울 80% + 캐시미어 20%")
                LabelScanButton { showLabelScan = true }

                // 4. 색상 및 특징
                FieldLabel("색상 및 특징 (쉼표로 구분)", "🎙️ 음성 입력", Accent.Blue) {
                    voice("색상과 특징을 말씀하세요") { traits = it }
                }
                FieldBox(traits, { traits = it }, singleLine = false, placeholder = "예: 카키, 무지, 면 · 생활방수")

                // 음성 원클릭 일괄 입력
                Surface(
                    onClick = {
                        voice("옷 정보를 한 번에 말씀하세요. 예: 가을용 카키색 면 자켓") { spoken ->
                            val filter = ClosetQueryParser.parse(spoken)
                            label = spoken.trim()
                            filter.category?.let { category = it }
                            filter.season?.let { season = it }
                            val parts = listOfNotNull(filter.color) + filter.tags
                            if (parts.isNotEmpty()) traits = parts.joinToString(", ")
                            speak("말씀하신 내용을 입력칸에 채웠습니다. 확인 후 등록 완료 버튼을 눌러 주세요.")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = Accent.PurpleBg,
                    contentColor = Accent.PurpleDark,
                    border = BorderStroke(2.dp, Accent.Purple)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(14.dp)) {
                        Text("🎙️ 음성으로 한 번에 말해서 입력하기", fontSize = 13.sp, fontWeight = FontWeight.Black, modifier = Modifier.speakAs("음성으로 한 번에 말해서 입력하기"))
                    }
                }

                // 하단 버튼
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BigButton(
                        "취소", onDismiss,
                        modifier = Modifier.weight(1f),
                        container = Color(0xFFE5E5E5), content = Color(0xFF262626),
                        border = Color(0xFFD4D4D4), fontSize = 14
                    )
                    BigButton(
                        "옷장에 등록 완료",
                        onClick = {
                            val name = label.trim()
                            if (name.isEmpty()) {
                                speak("옷 이름을 입력해 주세요.")
                            } else {
                                val parts = traits.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                                val resolved = category
                                    ?: ClosetQueryParser.parse(name).category
                                    ?: "상의"
                                onManual(name, resolved, season, parts.firstOrNull() ?: "기본", parts.drop(1), material.trim())
                                onDismiss()
                            }
                        },
                        modifier = Modifier.weight(1.4f),
                        container = BlueAction, border = Color(0xFF1D4ED8), fontSize = 14
                    )
                }
            }
        }
    }

    if (showLabelScan) {
        LabelScanDialog(
            onResult = { result ->
                material = result.text()
                traits = withMaterialTag(traits, result.materialTag())
                showLabelScan = false
            },
            onDismiss = { showLabelScan = false },
            speak = speak
        )
    }
}
