package com.jeoninhighschool.vstyle.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * AI 모델(Gemma) 다운로드 진행 창. 코디 추천과 신발/가방 사진 확인이 모두 이 모델을 쓰므로
 * 어느 탭에서 받기 시작하든 보이도록 화면과 무관하게 한 번만 띄운다.
 */
@Composable
fun ModelDownloadDialog(viewModel: MainViewModel) {
    val stylistUiState by viewModel.stylistUiState.collectAsStateWithLifecycle()

    if (!stylistUiState.isDownloadingModel) return
    AlertDialog(
        onDismissRequest = {},
        title = {
            Text(
                text = "✨ ${ResourceMessages.DOWNLOADING}",
                modifier = Modifier.speakAs("${ResourceMessages.DOWNLOADING}"),
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                color = Color(0xFF64FFDA)
            )
        },
        text = {
            Column {
                Text(
                    text = "더 정밀한 코디 설명과 사진 확인에 쓰는 리소스를 받고 있습니다.\n완료 후에는 오프라인에서도 사용할 수 있습니다.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { (stylistUiState.downloadProgressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = Color(0xFF64FFDA),
                    trackColor = Color.White.copy(alpha = 0.2f)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stylistUiState.downloadStatusMessage ?: ResourceMessages.DOWNLOADING,
                        fontSize = 11.sp,
                        color = Color.LightGray
                    )
                    Text(
                        text = "${stylistUiState.downloadProgressPercent}%",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFD54F)
                    )
                }
            }
        },
        confirmButton = {},
        containerColor = Color(0xFF1E1E2E)
    )
}
