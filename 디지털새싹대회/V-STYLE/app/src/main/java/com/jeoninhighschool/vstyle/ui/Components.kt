package com.jeoninhighschool.vstyle.ui

import androidx.compose.ui.semantics.heading
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette
import com.jeoninhighschool.vstyle.ui.theme.bestContent

/**
 * 화면 읽기 기능이 읽을 문구에서 이모지·장식 기호를 뺀다. ("🔊 댓글 읽기" → "댓글 읽기")
 * 모두 지워져 빈 문구가 되면 원래 문구를 그대로 쓴다.
 */
fun String.withoutEmoji(): String {
    val kept = StringBuilder()
    var i = 0
    while (i < length) {
        val cp = codePointAt(i)
        i += Character.charCount(cp)
        val decorative = cp in 0x1F000..0x1FAFF || cp in 0x2190..0x21FF || cp in 0x2300..0x23FF ||
            cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp == 0xFE0F || cp == 0x200D || cp == 0x2713 || cp == 0x2139
        if (!decorative) kept.appendCodePoint(cp)
    }
    return kept.toString().replace(Regex("\\s+"), " ").trim().ifEmpty { this }
}

/** 이 요소는 [text]에서 이모지를 뺀 문구로 읽게 한다. 눈에 보이는 글자는 그대로다. */
fun Modifier.speakAs(text: String): Modifier = semantics { contentDescription = text.withoutEmoji() }

/** 두껍게 칠한 큰 터치 버튼: 실제 물리 버튼을 누르는 듯한 쑥 들어감(Depth)과 반발력(Spring) 연출 */
@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = Color.Black,
    content: Color = Color.White,
    border: Color = container,
    fontSize: Int = 16
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val context = LocalContext.current

    LaunchedEffect(isPressed) {
        if (isPressed) {
            VStyleHaptics.btnPressDown(context)
        } else {
            VStyleHaptics.btnRelease(context)
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bigButtonScale"
    )

    val translateY by animateDpAsState(
        targetValue = if (isPressed) 3.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bigButtonTranslateY"
    )

    Surface(
        onClick = {
            VStyleHaptics.actionConfirm(context)
            onClick()
        },
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 52.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.translationY = translateY.toPx()
            }
            .speakAs(text),
        shape = RoundedCornerShape(20.dp),
        color = container,
        contentColor = content,
        border = BorderStroke(2.dp, border)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(text, fontSize = fontSize.sp, fontWeight = FontWeight.Black, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

/** 카드형 컨테이너 */
@Composable
fun StyleCard(
    modifier: Modifier = Modifier,
    container: Color = LocalPalette.current.card,
    border: Color = LocalPalette.current.border,
    borderWidth: Dp = 2.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(24.dp),
            color = container,
            border = BorderStroke(borderWidth, border),
            content = content
        )
    } else {
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(24.dp),
            color = container,
            border = BorderStroke(borderWidth, border),
            content = content
        )
    }
}

/** 컬러 선택 버튼 (선택 시 진하게) */
@Composable
fun ChoiceButton(
    text: String,
    selected: Boolean,
    accent: Color,
    soft: Color,
    softText: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    // 지정하지 않으면 배경색과 대비가 큰 쪽(검정/흰색)을 자동으로 쓴다
    selectedText: Color = Color.Unspecified
) {
    val onAccent = if (selectedText == Color.Unspecified) accent.bestContent() else selectedText
    Surface(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 52.dp)
            .speakAs(text)
            .semantics { this.selected = selected; role = Role.RadioButton },
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent else soft,
        contentColor = if (selected) onAccent else softText,
        // 선택 여부를 색뿐 아니라 ✓ 표시와 두꺼운 테두리로도 알린다
        border = BorderStroke(if (selected) 4.dp else 2.dp, accent)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(8.dp)) {
            Text(
                if (selected) "✓ $text" else text,
                fontSize = 14.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
    }
}

/** 상단 "← 홈으로 | 제목" 헤더 */
@Composable
fun ScreenHeader(
    title: String,
    backLabel: String = "홈으로",
    onBack: () -> Unit,
    /** true가 되는 순간 제목으로 초점을 옮긴다(화면 읽기 사용자가 결과 제목부터 듣도록). 평소에는 false로 둔다. */
    focusTitleWhen: Boolean = false,
    /** 제목에 초점이 갈 때 제목 대신 읽을 안내. null이면 제목을 그대로 읽는다. */
    titleDescription: String? = null,
    trailing: @Composable () -> Unit = {}
) {
    val p = LocalPalette.current
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(focusTitleWhen) {
        if (focusTitleWhen) runCatching { titleFocus.requestFocus() }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onBack,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = "$backLabel 돌아가기"; role = Role.Button },
            shape = RoundedCornerShape(16.dp),
            color = p.border,
            contentColor = p.textMain
        ) {
            Text(
                "← $backLabel",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                fontSize = 14.sp,
                fontWeight = FontWeight.Black
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, fontSize = 18.sp, fontWeight = FontWeight.Black, color = p.textMain,
                modifier = Modifier
                    .focusRequester(titleFocus)
                    .focusable()
                    .semantics {
                        heading()
                        if (titleDescription != null) contentDescription = titleDescription
                    }
            )
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun Pill(text: String, container: Color, content: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 10.dp, vertical = 3.dp)
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Black, color = content, modifier = Modifier.speakAs(text))
    }
}

@Composable
fun IconBox(emoji: String, container: Color, size: Dp = 48.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            // 장식용 이모지는 화면 읽기 기능이 읽지 않게 한다 (옆의 글자가 같은 뜻을 전달한다)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center
    ) {
        Text(emoji, fontSize = (size.value * 0.5f).sp)
    }
}

fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)
