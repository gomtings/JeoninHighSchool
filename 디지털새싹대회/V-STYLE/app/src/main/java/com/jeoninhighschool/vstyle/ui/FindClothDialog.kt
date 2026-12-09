package com.jeoninhighschool.vstyle.ui

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jeoninhighschool.vstyle.ai.ClothingProfile
import com.jeoninhighschool.vstyle.ai.GarmentMatcher
import com.jeoninhighschool.vstyle.ai.OnDeviceAiAnalyzer
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.ui.theme.Accent
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val MATCH_CONFIRM_FRAMES = 2
private const val MATCH_RESET_FRAMES = 3
private const val STATUS_SPEAK_COOLDOWN_MS = 4000L
private const val CLOSE_HAPTIC_COOLDOWN_MS = 2500L

/**
 * 추천된 코디의 옷을 실제 옷장에서 찾을 수 있도록 카메라로 비춘 옷과 비교해 음성과 진동으로 알려 준다.
 */
@Composable
fun FindClothDialog(
    items: List<ClothingItem>,
    viewModel: MainViewModel,
    speak: (String) -> Unit,
    onDismiss: () -> Unit
) {
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var target by remember(items) { mutableStateOf(items.first()) }
    var matchResult by remember {
        mutableStateOf(
            GarmentMatcher.Result(
                status = GarmentMatcher.Status.SEARCHING,
                message = "카메라 화면 가운데에 ${ClothingProfile.shortSpeechName(items.first())}을(를) 비춰 주세요."
            )
        )
    }
    var hitCount by remember { mutableIntStateOf(0) }
    var missCount by remember { mutableIntStateOf(0) }
    var confirmed by remember { mutableStateOf(false) }
    var lastSpokenAt by remember { mutableLongStateOf(0L) }
    var lastCloseHapticAt by remember { mutableLongStateOf(0L) }

    val matchingInFlight = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }

    val aiAnalyzer = remember(context) {
        OnDeviceAiAnalyzer(
            context = context,
            detectorModel = viewModel.detectorModelFile(),
            itemClassifier = { frame, rotation -> viewModel.classifyItem(frame, rotation) },
            garmentChecker = { cutout, category -> viewModel.checkGarment(cutout, category) }
        ) { analysis ->
            if (!matchingInFlight.compareAndSet(false, true)) return@OnDeviceAiAnalyzer
            val currentTarget = target
            scope.launch {
                try {
                    val result = viewModel.matchDetectedGarments(currentTarget, analysis)
                    // 프레임 처리 중 대상이 바뀌었으면 이전 대상의 판정은 버린다
                    if (currentTarget.id != target.id) return@launch

                    val isHit = result.status == GarmentMatcher.Status.MATCH ||
                        result.status == GarmentMatcher.Status.ATTRIBUTE_MATCH
                    val now = System.currentTimeMillis()

                    if (isHit) {
                        missCount = 0
                        hitCount += 1
                        if (!confirmed && hitCount >= MATCH_CONFIRM_FRAMES) {
                            confirmed = true
                            matchResult = result
                            VStyleHaptics.actionConfirm(context)
                            speak(result.message)
                            lastSpokenAt = now
                        } else if (confirmed) {
                            matchResult = result
                        }
                    } else {
                        hitCount = 0
                        if (confirmed) {
                            missCount += 1
                            if (missCount >= MATCH_RESET_FRAMES) {
                                confirmed = false
                                missCount = 0
                                matchResult = result
                            }
                        } else {
                            matchResult = result
                            if (result.status == GarmentMatcher.Status.CLOSE) {
                                if (now - lastCloseHapticAt >= CLOSE_HAPTIC_COOLDOWN_MS) {
                                    VStyleHaptics.tabSelect(context)
                                    lastCloseHapticAt = now
                                }
                                if (now - lastSpokenAt >= STATUS_SPEAK_COOLDOWN_MS) {
                                    speak(result.message)
                                    lastSpokenAt = now
                                }
                            } else if (result.status == GarmentMatcher.Status.DIFFERENT &&
                                now - lastSpokenAt >= STATUS_SPEAK_COOLDOWN_MS
                            ) {
                                speak(result.message)
                                lastSpokenAt = now
                            }
                        }
                    }
                } finally {
                    matchingInFlight.set(false)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        speak("${ClothingProfile.shortSpeechName(target)} 찾기 화면입니다. 카메라를 옷에 비춰 주세요.")
        lastSpokenAt = System.currentTimeMillis()
    }

    DisposableEffect(Unit) {
        onDispose {
            aiAnalyzer.close()
            viewModel.onCameraClosed()
            executor.shutdown()
        }
    }

    fun bindCamera(previewView: PreviewView) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .apply { setAnalyzer(executor, aiAnalyzer) }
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }.also { bindCamera(it) }
                },
                update = { },
                modifier = Modifier.fillMaxSize()
            )

            // 상단: 닫기 + 찾을 옷 선택
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = {
                            VStyleHaptics.btnRelease(context)
                            onDismiss()
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.78f),
                        contentColor = Color.White,
                        border = BorderStroke(2.dp, Color.White.copy(alpha = 0.45f)),
                        modifier = Modifier.semantics { contentDescription = "내 옷 찾기 닫기" }
                    ) {
                        Text(
                            "← 닫기",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.Black.copy(alpha = 0.78f),
                        contentColor = Color.White
                    ) {
                        Text(
                            "📷 찾을 옷 고르기",
                            modifier = Modifier
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                                .speakAs("찾을 옷 고르기"),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 2.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        val isSelected = item.id == target.id
                        val name = ClothingProfile.shortSpeechName(item)
                        Surface(
                            onClick = {
                                VStyleHaptics.optionSelect(context)
                                target = item
                                hitCount = 0
                                missCount = 0
                                confirmed = false
                                val prompt = "찾을 옷을 ${name}로 바꿨습니다. 카메라로 옷을 비춰 주세요."
                                matchResult = GarmentMatcher.Result(
                                    status = GarmentMatcher.Status.SEARCHING,
                                    message = "카메라 화면 가운데에 ${name}을(를) 비춰 주세요."
                                )
                                speak(prompt)
                                lastSpokenAt = System.currentTimeMillis()
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) Accent.Blue else Color.Black.copy(alpha = 0.78f),
                            contentColor = Color.White,
                            border = BorderStroke(if (isSelected) 3.dp else 1.dp, if (isSelected) Color.White else Color.White.copy(alpha = 0.4f)),
                            modifier = Modifier.semantics {
                                selected = isSelected
                                role = Role.RadioButton
                                contentDescription = "${item.category} $name"
                            }
                        ) {
                            Text(
                                text = (if (isSelected) "✓ " else "") + "${item.category} · $name",
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
            }

            // 하단: 매칭 상태 카드 (색 + 아이콘 + 두꺼운 테두리 + 라이브 리전)
            val (cardBg, cardBorder, badgeText) = when (matchResult.status) {
                GarmentMatcher.Status.MATCH -> Triple(Color(0xFF065F46), Color(0xFF34D399), "✅ 일치! 찾던 옷이에요")
                GarmentMatcher.Status.ATTRIBUTE_MATCH -> Triple(Color(0xFF065F46), Color(0xFF34D399), "✅ 조건 일치 (색상·종류)")
                GarmentMatcher.Status.CLOSE -> Triple(Color(0xFF78350F), Color(0xFFFBBF24), "🔍 비슷한 옷 감지")
                GarmentMatcher.Status.DIFFERENT -> Triple(Color(0xFF1E293B), Color(0xFF94A3B8), "↔️ 다른 옷")
                GarmentMatcher.Status.SEARCHING -> Triple(Color.Black.copy(alpha = 0.85f), Color.White.copy(alpha = 0.6f), "📷 탐색 중")
            }

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                shape = RoundedCornerShape(24.dp),
                color = cardBg,
                contentColor = Color.White,
                border = BorderStroke(3.dp, cardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = badgeText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        color = cardBorder
                    )
                    Text(
                        text = matchResult.message,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Black
                    )
                    if (target.embedding == null) {
                        Text(
                            text = "※ 사진 없이 등록된 옷이라 색상과 종류로 비교합니다.",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton(
                            text = "🔊 안내 다시 듣기",
                            onClick = { speak(matchResult.message) },
                            modifier = Modifier.weight(1f),
                            container = Accent.Indigo,
                            fontSize = 14
                        )
                        if (confirmed) {
                            Spacer(Modifier.width(2.dp))
                            BigButton(
                                text = "🔁 다시 찾기",
                                onClick = {
                                    confirmed = false
                                    hitCount = 0
                                    missCount = 0
                                    val name = ClothingProfile.shortSpeechName(target)
                                    val msg = "다시 찾습니다. 카메라를 ${name}에 비춰 주세요."
                                    matchResult = GarmentMatcher.Result(GarmentMatcher.Status.SEARCHING, msg)
                                    speak(msg)
                                    lastSpokenAt = System.currentTimeMillis()
                                },
                                modifier = Modifier.weight(1f),
                                container = Color.White,
                                content = Color.Black,
                                fontSize = 14
                            )
                        }
                    }
                }
            }
        }
    }
}
