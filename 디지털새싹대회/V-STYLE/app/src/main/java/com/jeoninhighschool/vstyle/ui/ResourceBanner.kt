package com.jeoninhighschool.vstyle.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 모델과 코디 규칙 등 앱이 내려받는 것을 모두 "리소스"로 부르며 화면과 음성에서 같은 문구를 쓴다. */
object ResourceMessages {
    const val DOWNLOADING = "리소스를 다운로드 중입니다"
    const val DONE = "리소스 다운로드가 끝났습니다"
    const val FAILED = "리소스 다운로드에 실패했습니다. 네트워크를 확인해 주세요."
    const val INTERRUPTED = "리소스 다운로드가 중단되었습니다. 이어서 받을 수 있어요."

    /** "나중에 받기"가 무엇을 뜻하는지. 화면 글과 음성이 같은 문장을 쓴다. */
    const val SKIP_EXPLAIN = "나중에 받기를 누르면 지금은 홈을 먼저 열어요. 받던 부분은 남아 있고, 정밀 설명이 필요할 때 이어서 받아요."

    /** "01:02:05" -> "1시간 2분 5초". 0인 단위는 빼고, 전부 0이면 "곧 끝남". */
    fun spokenDuration(hms: String): String {
        val parts = hms.split(":").mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return hms
        val (h, m, s) = parts
        val text = listOfNotNull(
            h.takeIf { it > 0 }?.let { "${it}시간" },
            m.takeIf { it > 0 }?.let { "${it}분" },
            s.takeIf { it > 0 && h == 0 }?.let { "${it}초" }
        ).joinToString(" ")
        return text.ifEmpty { "곧 끝남" }
    }

    /** 받는 중 안내 한 줄. 화면에 보이는 글과 화면 읽기(토크백)가 읽는 글이 같도록 한 곳에서 만든다. */
    fun progressLine(step: Int, stepCount: Int, percent: Int, sizeText: String, remaining: String?): String {
        val size = if (sizeText.isNotEmpty()) "전체 약 $sizeText, " else ""
        val left = remaining?.let { "남은 시간 ${spokenDuration(it)}" } ?: "남은 시간 계산 중"
        return "${size}${stepCount}개 중 ${step}번째 파일, ${percent}퍼센트, $left"
    }
}

/**
 * 코디 규칙처럼 작은 리소스를 받는 동안 화면 위쪽에 보이는 알림. 순식간에 끝나도 알아볼 수 있게 잠깐 유지한다.
 * 모델을 받을 때는 진행률 화면이나 창이 같은 문구를 이미 보여 주므로 겹치지 않게 숨긴다.
 */
@Composable
fun ResourceBanner(viewModel: MainViewModel, modifier: Modifier = Modifier) {
    val downloading by viewModel.resourceDownloading.collectAsStateWithLifecycle()
    val setup by viewModel.modelSetup.collectAsStateWithLifecycle()
    val stylist by viewModel.stylistUiState.collectAsStateWithLifecycle()

    if (!downloading || setup.phase == ModelSetupPhase.DOWNLOADING || stylist.isDownloadingModel) return
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.inverseSurface
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.inverseOnSurface
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = ResourceMessages.DOWNLOADING,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.inverseOnSurface
            )
        }
    }
}
