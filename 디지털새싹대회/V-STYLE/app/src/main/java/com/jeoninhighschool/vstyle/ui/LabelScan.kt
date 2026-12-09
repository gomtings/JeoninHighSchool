package com.jeoninhighschool.vstyle.ui

import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.jeoninhighschool.vstyle.ai.CompositionParser
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

private const val ANALYSIS_INTERVAL_MS = 600L
private const val RECENT_LIMIT = 6
private const val CONFIRM_COUNT = 2       // 같은 결과가 이만큼 나와야 인정한다
private const val HINT_INTERVAL_MS = 9000L

/**
 * 옷 안쪽 케어 라벨을 카메라로 비추면 글자를 읽어 혼용률(예: 울 80% + 캐시미어 20%)을 찾아 준다.
 * 라벨 글자는 작아서 높은 해상도로 읽고, 여러 프레임에서 같은 결과가 나오고 합이 100%일 때만 인정한다.
 */
@Composable
fun LabelScanDialog(
    onResult: (CompositionParser.Result) -> Unit,
    onDismiss: () -> Unit,
    speak: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var found by remember { mutableStateOf<CompositionParser.Result?>(null) }
    var attempt by remember { mutableStateOf(0) }       // 다시 찍기를 누를 때마다 늘어난다
    val recent = remember { ArrayDeque<String>() }

    val executor = remember { Executors.newSingleThreadExecutor() }
    val recognizer = remember { TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()) }
    DisposableEffect(Unit) {
        onDispose {
            recognizer.close()
            executor.shutdown()
        }
    }

    LaunchedEffect(Unit) { speak("옷 안쪽의 라벨을 카메라에 가까이 비춰 주세요. 글자가 보이도록 밝은 곳에서 평평하게 펴 주세요.") }
    // 한동안 못 읽으면 도움말을 다시 알려 준다
    LaunchedEffect(attempt, found) {
        if (found != null) return@LaunchedEffect
        while (true) {
            delay(HINT_INTERVAL_MS)
            speak("아직 읽지 못했어요. 라벨을 조금 더 가까이, 또는 더 밝은 곳에서 비춰 주세요.")
        }
    }

    // 카메라는 화면이 처음 만들어질 때 한 번만 연결한다 (상태가 바뀔 때마다 다시 연결하지 않는다)
    fun bindCamera(previewView: PreviewView) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }

            // 작은 글자를 읽으려면 해상도가 높아야 한다
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                        )
                        .build()
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            var lastAnalyzed = 0L
            analysis.setAnalyzer(executor) { proxy ->
                val image = proxy.image
                val now = System.currentTimeMillis()
                if (found != null || image == null || now - lastAnalyzed < ANALYSIS_INTERVAL_MS) {
                    proxy.close()
                    return@setAnalyzer
                }
                lastAnalyzed = now
                val input = InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees)
                recognizer.process(input)
                    .addOnSuccessListener { text ->
                        val parsed = CompositionParser.parse(text.text) ?: return@addOnSuccessListener
                        val key = parsed.text()
                        recent.addLast(key)
                        if (recent.size > RECENT_LIMIT) recent.removeFirst()
                        if (found == null && recent.count { it == key } >= CONFIRM_COUNT) {
                            found = parsed
                            speak("${parsed.text().replace("%", " 퍼센트")}로 읽었습니다. 맞으면 이 내용으로 입력을 눌러 주세요.")
                        }
                    }
                    .addOnCompleteListener { proxy.close() }
            }

            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }.also { bindCamera(it) }
                },
                update = { },
                modifier = Modifier.fillMaxSize()
            )

            // 위쪽 안내
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(16.dp),
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.7f),
                contentColor = Color.White
            ) {
                Text(
                    "🏷 옷 안쪽 라벨(혼용률)을 비춰 주세요",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp).speakAs("옷 안쪽 라벨(혼용률)을 비춰 주세요"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center
                )
            }

            // 아래 결과 / 버튼
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val result = found
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = Color.Black.copy(alpha = 0.78f),
                    contentColor = Color.White
                ) {
                    Text(
                        if (result == null) "글자를 찾는 중입니다…" else "읽은 내용: ${result.text()}",
                        modifier = Modifier.padding(16.dp),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton(
                        "취소", onDismiss,
                        modifier = Modifier.weight(1f),
                        container = Color(0xFFE5E5E5), content = Color(0xFF262626), border = Color(0xFFD4D4D4)
                    )
                    if (result != null) {
                        BigButton(
                            "다시 찍기",
                            onClick = {
                                found = null
                                recent.clear()
                                attempt++
                                speak("다시 읽겠습니다. 라벨을 비춰 주세요.")
                            },
                            modifier = Modifier.weight(1f),
                            container = Color(0xFFFBBF24), content = Color.Black, border = Color(0xFFF59E0B)
                        )
                        BigButton(
                            "이 내용으로 입력",
                            onClick = { onResult(result) },
                            modifier = Modifier.weight(1.4f),
                            container = Color(0xFF2563EB)
                        )
                    }
                }
            }
        }
    }
}
