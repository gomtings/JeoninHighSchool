package com.jeoninhighschool.vstyle.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

data class StylePalette(
    val bg: Color,
    val card: Color,
    val primary: Color,
    val onPrimary: Color,
    val border: Color,
    val textMain: Color,
    val textSub: Color,
    val headerBg: Color,
    val headerText: Color,
    val isDark: Boolean = false
) {
    fun toColorScheme(): ColorScheme = if (isDark) {
        darkColorScheme(
            primary = primary, onPrimary = onPrimary,
            background = bg, onBackground = textMain,
            surface = card, onSurface = textMain,
            surfaceVariant = Color(0xFF27272A), onSurfaceVariant = textMain,
            primaryContainer = Color(0xFF3F3F46), onPrimaryContainer = primary
        )
    } else {
        lightColorScheme(
            primary = primary, onPrimary = onPrimary,
            background = bg, onBackground = textMain,
            surface = card, onSurface = textMain,
            surfaceVariant = bg, onSurfaceVariant = textMain,
            primaryContainer = border, onPrimaryContainer = textMain
        )
    }
}

enum class ThemeMode(val label: String, val palette: StylePalette, val dot: Color) {
    SIMPLE(
        "심플 화이트",
        StylePalette(
            Color(0xFFF4F4F5), Color.White, Color.Black, Color.White, Color(0xFFE4E4E7),
            Color(0xFF09090B), Color(0xFF52525B), Color.Black, Color.White
        ),
        Color.Black
    ),
    MINT(
        "프레시 민트",
        StylePalette(
            Color(0xFFF0FDF4), Color.White, Color(0xFF047857), Color.White, Color(0xFFBBF7D0),
            Color(0xFF064E3B), Color(0xFF047857), Color(0xFF065F46), Color.White
        ),
        Color(0xFF047857)
    ),
    PINK(
        "러블리 핑크",
        StylePalette(
            Color(0xFFFFF1F2), Color.White, Color(0xFFE11D48), Color.White, Color(0xFFFECDD3),
            Color(0xFF881337), Color(0xFFBE123C), Color(0xFF9F1239), Color.White
        ),
        Color(0xFFE11D48)
    ),
    SKY(
        "스카이 블루",
        StylePalette(
            Color(0xFFF0F9FF), Color.White, Color(0xFF0369A1), Color.White, Color(0xFFBAE6FD),
            Color(0xFF0C4A6E), Color(0xFF0369A1), Color(0xFF075985), Color.White
        ),
        Color(0xFF0369A1)
    ),
    PURPLE(
        "트렌디 퍼플",
        StylePalette(
            Color(0xFFFAF5FF), Color.White, Color(0xFF6D28D9), Color.White, Color(0xFFE9D5FF),
            Color(0xFF4C1D95), Color(0xFF6D28D9), Color(0xFF5B21B6), Color.White
        ),
        Color(0xFF6D28D9)
    ),
    CONTRAST(
        "고대비 다크",
        StylePalette(
            Color.Black, Color(0xFF121212), Color(0xFFFACC15), Color.Black, Color(0xFF3F3F46),
            Color.White, Color(0xFFD4D4D8), Color(0xFF18181B), Color(0xFFFACC15), isDark = true
        ),
        Color(0xFFFACC15)
    ),

    // 색각 이상 친화: 적록 구분을 쓰지 않고, 색맹에서도 구분되는 파랑(Okabe-Ito)과 명도 차이를 쓴다
    COLORBLIND(
        "색각 이상 친화",
        StylePalette(
            Color(0xFFF8FAFC), Color.White, Color(0xFF0072B2), Color.White, Color(0xFFCBD5E1),
            Color(0xFF0B1F33), Color(0xFF1E4F7A), Color(0xFF004C7A), Color.White
        ),
        Color(0xFF0072B2)
    )
}

/** WCAG 대비 비율 (1..21). 일반 글자는 4.5 이상, 큰 글자·아이콘은 3 이상이 기준이다. */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/** 이 색 위에 올릴 글자색: 검정·흰색 중 대비가 더 큰 쪽 */
fun Color.bestContent(): Color =
    if (contrastRatio(this, Color.Black) >= contrastRatio(this, Color.White)) Color.Black else Color.White

/** 글씨 크기 3단계 (index.html의 font-size-md/lg/xl 대응) */
enum class FontSizeMode(val label: String, val scale: Float) {
    MEDIUM("보통", 1.0f),
    LARGE("크게", 1.15f),
    XLARGE("아주 크게", 1.3f)
}

val LocalPalette = staticCompositionLocalOf { ThemeMode.SIMPLE.palette }

/** 홈 메뉴 카드/상황 버튼 등에 쓰는 고정 포인트 색 (index.html의 amber/sky/pink/purple 계열) */
object Accent {
    val Amber = Color(0xFFF59E0B); val AmberBg = Color(0xFFFFFBEB); val AmberDark = Color(0xFF451A03)
    val Sky = Color(0xFF38BDF8); val SkyBg = Color(0xFFF0F9FF); val SkyDark = Color(0xFF082F49)
    val Pink = Color(0xFFF472B6); val PinkBg = Color(0xFFFDF2F8); val PinkDark = Color(0xFF500724)
    val Purple = Color(0xFFC084FC); val PurpleBg = Color(0xFFFAF5FF); val PurpleDark = Color(0xFF3B0764)
    val Emerald = Color(0xFF34D399); val EmeraldBg = Color(0xFFECFDF5); val EmeraldDark = Color(0xFF022C22)
    val Blue = Color(0xFF2563EB); val Rose = Color(0xFFE11D48); val Indigo = Color(0xFF4F46E5)
}
