package com.jeoninhighschool.vstyle.ui

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 앱을 처음 켠 뒤(권한 확인 다음) AI 모듈(Gemma)을 준비하는 화면. 받는 동안 진행 상황을 음성으로도 알려 준다.
 * 언제든 "나중에 받기"로 메인에 들어갈 수 있고, 그 경우 필요할 때 자동으로 받는다.
 */
@Composable
fun ModelSetupScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val state by viewModel.modelSetup.collectAsStateWithLifecycle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "✨ 리소스 준비",
            modifier = Modifier.speakAs("리소스 준비"),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 28.sp
        )
        Spacer(modifier = Modifier.height(16.dp))

        when (state.phase) {
            ModelSetupPhase.CHECKING, ModelSetupPhase.DONE -> {
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(12.dp))
                Text("확인하는 중이에요...", fontSize = 14.sp, lineHeight = 20.sp)
            }

            ModelSetupPhase.PROMPT -> {
                SetupMessage(state.message ?: "리소스(약 ${state.sizeText})를 준비해요.")
                Spacer(modifier = Modifier.height(8.dp))
                SetupMessage(ResourceMessages.SKIP_EXPLAIN)
                val context = LocalContext.current
                if (remember { isMeteredNetwork(context) }) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "모바일 데이터를 사용 중이에요. Wi-Fi에서 받는 것을 권장해요.",
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Button(
                    onClick = { viewModel.startModelDownload() },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("지금 받기", fontSize = 15.sp, lineHeight = 20.sp) }
                SkipButton(onClick = { viewModel.skipModelSetup() })
            }

            ModelSetupPhase.DOWNLOADING -> {
                SetupMessage("${ResourceMessages.DOWNLOADING}. 약 ${state.sizeText}")
                Spacer(modifier = Modifier.height(20.dp))
                LinearProgressIndicator(
                    progress = { (state.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                )
                Spacer(modifier = Modifier.height(8.dp))
                // 읽는 글과 보이는 글이 같다. 값이 바뀔 때마다 화면 읽기가 다시 읽지 않도록 퍼센트가 5 단위로 바뀔 때만 알린다
                val progressText = ResourceMessages.progressLine(state.step, state.stepCount, state.progressPercent, state.sizeText, state.remainingText)
                val announced = remember(state.progressPercent / 5) { progressText }
                Text(
                    text = progressText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 22.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics {
                        contentDescription = announced
                        liveRegion = LiveRegionMode.Polite
                    }
                )
                SkipButton(onClick = { viewModel.skipModelSetup() })
            }

            ModelSetupPhase.FAILED -> {
                SetupMessage(state.message ?: "리소스를 준비하지 못했어요.")
                if (state.canDownload) {
                    Spacer(modifier = Modifier.height(8.dp))
                    SetupMessage(ResourceMessages.SKIP_EXPLAIN)
                }
                Spacer(modifier = Modifier.height(20.dp))
                if (state.canDownload) {
                    Button(
                        onClick = {
                            // 크기를 아는 상태(받다 중단됨)에서는 바로 이어받고, 서버에 못 닿았던 경우에는 처음부터 다시 확인한다
                            if (state.sizeText.isNotEmpty()) viewModel.startModelDownload() else viewModel.retryModelSetup()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("다시 시도", fontSize = 15.sp, lineHeight = 20.sp) }
                }
                SkipButton(onClick = { viewModel.skipModelSetup() })
            }
        }
    }
}

@Composable
private fun SetupMessage(text: String) {
    Text(
        text = text,
        fontSize = 15.sp,
        lineHeight = 22.sp,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun SkipButton(onClick: () -> Unit) {
    Spacer(modifier = Modifier.height(12.dp))
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth()
    ) { Text("나중에 받기", fontSize = 15.sp, lineHeight = 20.sp) }
}

/** 데이터 요금이 드는(모바일 데이터 등) 네트워크에 연결되어 있으면 true. */
private fun isMeteredNetwork(context: Context): Boolean =
    runCatching {
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
    }.getOrDefault(false)
