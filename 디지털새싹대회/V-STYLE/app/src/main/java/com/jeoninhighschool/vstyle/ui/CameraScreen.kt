package com.jeoninhighschool.vstyle.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.jeoninhighschool.vstyle.ai.ColorNamer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jeoninhighschool.vstyle.ai.ColorTone
import com.jeoninhighschool.vstyle.ai.AiAnalysisResult
import com.jeoninhighschool.vstyle.ai.DetectedFashionItem
import com.jeoninhighschool.vstyle.ai.FashionDetailDescription
import com.jeoninhighschool.vstyle.ai.ItemGuess
import com.jeoninhighschool.vstyle.ai.OnDeviceAiAnalyzer
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

@Composable
fun CameraScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val cameraUiState by viewModel.cameraUiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }

    // 색 스포이트: 화면을 누르면 그 자리의 색 이름을 글과 음성으로 알려 준다
    var picked by remember { mutableStateOf<PickedColor?>(null) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    fun pickAt(x: Float, y: Float) {
        val bitmap = previewViewRef?.bitmap ?: return
        if (previewSize.width == 0 || previewSize.height == 0) return
        val result = sampleColor(
            bitmap,
            (x / previewSize.width * bitmap.width).toInt(),
            (y / previewSize.height * bitmap.height).toInt()
        )
        picked = result.copy(at = Offset(x, y))
        viewModel.speechManager.speak(result.spoken)
    }
    val aiAnalyzer = remember(context) {
        OnDeviceAiAnalyzer(
            context = context,
            detectorModel = viewModel.detectorModelFile(),
            itemClassifier = { frame, rotation -> viewModel.classifyItem(frame, rotation) },
            garmentChecker = { cutout, category -> viewModel.checkGarment(cutout, category) }
        ) { result ->
            // 색상(colorTag)과 누끼 이미지(cutout)는 분석기가 옷 마스크 기준으로 옷마다 채워 준다
            val itemsWithColorLabel = result.items.map { item ->
                val color = item.colorDetail.ifBlank { item.colorTag }
                if (color != "기본" && !item.label.startsWith(color)) {
                    item.copy(label = "$color ${item.label}")
                } else {
                    item
                }
            }
            viewModel.updateAiResult(result.copy(items = itemsWithColorLabel))
        }
    }

    LaunchedEffect(cameraUiState.aiMode) {
        aiAnalyzer.setMode(cameraUiState.aiMode)
    }

    LaunchedEffect(cameraUiState.saveSuccessMessage) {
        cameraUiState.saveSuccessMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearSaveSuccessMessage()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            aiAnalyzer.close()
            viewModel.onCameraClosed()
            cameraExecutor.shutdown()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewViewRef = this
                }
            },
            update = { previewView ->
                previewViewRef = previewView
                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                    val cameraSelector = CameraSelector.Builder()
                        .requireLensFacing(cameraUiState.lensFacing)
                        .build()

                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    if (cameraUiState.isLiveAnalysisEnabled) {
                        imageAnalysis.setAnalyzer(cameraExecutor, aiAnalyzer)
                    }

                    try {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            cameraSelector,
                            preview,
                            imageAnalysis
                        )
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }, ContextCompat.getMainExecutor(context))
            },
            modifier = Modifier.fillMaxSize()
        )

        // 색 스포이트: 투명한 층이 화면 터치를 받고, 스크린리더 사용자는 "두 번 누르기"로 가운데 색을 확인한다
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { previewSize = it }
                .pointerInput(Unit) { detectTapGestures { pickAt(it.x, it.y) } }
                .semantics {
                    contentDescription = "카메라 화면"
                    onClick(label = "화면 가운데 색 이름 듣기") {
                        pickAt(previewSize.width / 2f, previewSize.height / 2f)
                        true
                    }
                }
        ) {
            picked?.let { mark ->
                // 어떤 배경에서도 보이도록 흰 고리와 검은 고리를 겹친다
                Box(
                    modifier = Modifier
                        .offset { IntOffset(mark.at.x.toInt() - 18.dp.roundToPx(), mark.at.y.toInt() - 18.dp.roundToPx()) }
                        .size(36.dp)
                        .border(3.dp, Color.White, CircleShape)
                        .padding(3.dp)
                        .border(2.dp, Color.Black, CircleShape)
                )
            }
        }

        // 스포이트 결과 (처음에는 사용법)
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 70.dp, start = 16.dp, end = 16.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = RoundedCornerShape(16.dp),
            color = Color.Black.copy(alpha = 0.75f),
            contentColor = Color.White
        ) {
            Text(
                text = picked?.banner ?: "🎯 화면을 누르면 그 부분의 색 이름을 알려 드려요",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    .speakAs(picked?.banner ?: "화면을 누르면 그 부분의 색 이름을 알려 드려요"),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }

        // Top Header
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 16.dp, start = 16.dp, end = 16.dp),
            shape = RoundedCornerShape(24.dp),
            color = Color.Black.copy(alpha = 0.65f),
            contentColor = Color.White
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "📷 의류 스캔 및 AI 옷장 등록",
                    modifier = Modifier.speakAs("📷 의류 스캔 및 AI 옷장 등록"),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    color = Color.White
                )
            }
        }

        // Bottom Results Panel & Controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // 촬영 안내(음성으로도 알려 준다). 같은 문장이 화면에도 보이게 한다
            cameraUiState.guideHint?.let { hint ->
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xCC000000)) {
                    Text(
                        text = "💡 $hint",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).speakAs(hint)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
            cameraUiState.pendingItem?.let { guess ->
                PendingItemCard(
                    guess = guess,
                    onRegister = { viewModel.registerPendingItem() },
                    onDismiss = { viewModel.dismissPendingItem() }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            cameraUiState.aiResult?.let { result ->
                StyleAiResultCard(
                    result = result,
                    onGetDetailDescription = { item ->
                        viewModel.getFashionDetailDescription(item)
                    },
                    onSaveItemToCloset = { item ->
                        // 누끼 이미지가 있으면 ViewModel이 저장하고, 없을 때만 현재 화면을 저장한다
                        val savedPath = if (item.cutout == null) {
                            previewViewRef?.bitmap?.let { saveBitmapToFile(context, it) }
                        } else {
                            null
                        }
                        viewModel.saveDetectedItemToCloset(item, savedPath)
                    },
                    onSaveAccessory = { guess -> viewModel.registerAccessory(guess) },
                    onSpeakResult = { text ->
                        viewModel.speechManager.speak(text)
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Action Buttons (Padding at end leaves room for FloatingActionButton)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 100.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { viewModel.toggleLiveAnalysis() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (cameraUiState.isLiveAnalysisEnabled) Color(0xFF00C853) else Color.Gray
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = if (cameraUiState.isLiveAnalysisEnabled) "AI 스캔 중" else "AI 스캔 정지",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 18.sp
                    )
                }

                Button(
                    onClick = { viewModel.switchCameraLens() },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "카메라 전환",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}

@Composable
fun StyleAiResultCard(
    result: AiAnalysisResult,
    onGetDetailDescription: (DetectedFashionItem) -> FashionDetailDescription,
    onSaveItemToCloset: (DetectedFashionItem) -> Unit,
    onSaveAccessory: (ItemGuess) -> Unit,
    onSpeakResult: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF1E1E2C).copy(alpha = 0.92f)
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "👔 감지된 패션 아이템",
                    modifier = Modifier.speakAs("👔 감지된 패션 아이템"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    lineHeight = 20.sp
                )
                OutlinedButton(
                    onClick = {
                        val text = if (result.items.isNotEmpty()) {
                            val primary = result.items.first()
                            val detail = onGetDetailDescription(primary)
                            "감지된 옷: ${primary.category} ${primary.label}. AI 디테일 분석. ${detail.title}. 구조: ${detail.structureAndDesign}. 기능: ${detail.featuresAndFunction}"
                        } else if (result.accessories.isNotEmpty()) {
                            "감지된 소품: ${result.accessories.joinToString(", ") { it.label }}"
                        } else {
                            "카메라에 선명한 의류가 비춰지지 않았습니다."
                        }
                        onSpeakResult(text)
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "🔊 음성 듣기",
                        modifier = Modifier.speakAs("🔊 음성 듣기"),
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        color = Color(0xFF64FFDA)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (!result.isSuccess) {
                Text(
                    text = "⚠ 분석 오류: ${result.errorMessage}",
                    modifier = Modifier.speakAs("⚠ 분석 오류: ${result.errorMessage}"),
                    color = Color(0xFFFF8A80),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            } else {
                if (result.items.isEmpty() && result.accessories.isEmpty()) {
                    Text(
                        text = "옷 전체가 화면 중앙에 보이도록, 밝은 곳에서 선명하게 비춰 주세요.",
                        color = Color.LightGray,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    // 옷이 없고 소품만 보일 수 있다 (그때는 디자인 디테일 패널이 없다)
                    val primaryItem = result.items.firstOrNull()
                    val defaultDetail = primaryItem?.let { onGetDetailDescription(it) }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(result.items) { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ClothingImageThumbnail(
                                        imagePath = item.imagePath,
                                        category = item.category,
                                        cutout = item.cutout,
                                        // 검은 옷은 밝은 바탕, 흰/연한 옷은 어두운 바탕에 올려 묻히지 않게 하고 조금 크게 보여 준다
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(remember(item.cutout) { thumbnailBackdrop(item.cutout) })
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = "[${item.category}] ${item.label}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 16.sp,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = "확신도: ${(item.confidence * 100).toInt()}% • 계절: ${item.season}",
                                            fontSize = 12.sp,
                                            lineHeight = 14.sp,
                                            color = Color.Gray
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Button(
                                        onClick = { onSaveItemToCloset(item) },
                                        modifier = Modifier.speakAs("${item.category} ${item.label} 옷장에 저장"),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary
                                        )
                                    ) {
                                        Text(
                                            text = "+ 옷장에 저장",
                                            fontSize = 12.sp,
                                            lineHeight = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                        // 옷과 함께 보이는 소품 (신발/가방/모자 등)
                        items(result.accessories) { guess ->
                            AccessoryChip(guess = guess, onSave = { onSaveAccessory(guess) })
                        }
                    }

                    // DEFAULT AI Detailed Design Description Panel (No button click required!)
                    if (defaultDetail != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFF28283D)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "✨ AI 디자인 디테일: ${defaultDetail.title}",
                                    modifier = Modifier.speakAs("✨ AI 디자인 디테일: ${defaultDetail.title}"),
                                    color = Color(0xFF64FFDA),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                                Text(
                                    text = "자동 분석",
                                    fontSize = 12.sp,
                                    color = Color.LightGray
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = "📌 기본 구조 및 디자인",
                                modifier = Modifier.speakAs("📌 기본 구조 및 디자인"),
                                color = Color(0xFFFFD54F),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                            Text(
                                text = defaultDetail.structureAndDesign,
                                color = Color.White,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = "🛡️ 기능 및 디테일",
                                modifier = Modifier.speakAs("🛡️ 기능 및 디테일"),
                                color = Color(0xFFFFD54F),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                            Text(
                                text = defaultDetail.featuresAndFunction,
                                color = Color.White,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = "💡 상태 및 활용 팁",
                                modifier = Modifier.speakAs("💡 상태 및 활용 팁"),
                                color = Color(0xFFFFD54F),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                            Text(
                                text = defaultDetail.usageAndStatusTip,
                                color = Color.White,
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}

/** 결과 카드에서 옷 옆에 나란히 보이는 소품 칩. 옷 칩과 같은 모양이고, 저장 버튼은 소품 등록([MainViewModel.registerAccessory])으로 이어진다. */
@Composable
private fun AccessoryChip(guess: ItemGuess, onSave: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                bitmap = guess.image.asImageBitmap(),
                contentDescription = guess.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = "[${guess.category}] ${guess.label}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "색상: ${ColorTone.describe(guess.colorTag, guess.colorDetail)}",
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    color = Color.Gray
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onSave,
                modifier = Modifier.speakAs("${guess.label} 옷장에 저장"),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Text(
                    text = "+ 옷장에 저장",
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/** YOLO가 옷을 찾지 못했을 때 CLIP이 판정한 신발/가방/모자를 보여 주고 등록 여부를 묻는다. */
@Composable
private fun PendingItemCard(
    guess: ItemGuess,
    onRegister: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E1E2E))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                bitmap = guess.image.asImageBitmap(),
                contentDescription = guess.label,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${guess.category} 인식: ${guess.label}",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 20.sp,
                    color = Color.White
                )
                Text(
                    text = "색상: ${ColorTone.describe(guess.colorTag, guess.colorDetail)} • \"등록\"이라고 말해도 돼요",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = Color.LightGray
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onRegister,
                modifier = Modifier.speakAs("${guess.label} 옷장에 등록"),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00C853)),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("등록", fontSize = 13.sp, lineHeight = 18.sp)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.speakAs("${guess.label} 등록 취소")) {
                Text("취소", fontSize = 13.sp, lineHeight = 18.sp, color = Color.LightGray)
            }
        }
    }
}

private const val THUMBNAIL_MAX_SIDE_PX = 256

private val thumbnailCache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
}

private fun decodeSampledThumbnail(path: String): Bitmap? {
    val file = File(path)
    if (!file.exists()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > THUMBNAIL_MAX_SIDE_PX * 2) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample }
    )
}

@Composable
fun ClothingImageThumbnail(
    modifier: Modifier = Modifier,
    imagePath: String?,
    category: String = "",
    cutout: Bitmap? = null
) {
    val fileBitmap by produceState<Bitmap?>(
        initialValue = imagePath?.let { thumbnailCache.get(it) },
        key1 = imagePath,
        key2 = cutout
    ) {
        if (cutout != null || imagePath.isNullOrEmpty()) {
            value = null
            return@produceState
        }
        value = thumbnailCache.get(imagePath) ?: withContext(Dispatchers.IO) {
            runCatching { decodeSampledThumbnail(imagePath) }.getOrNull()
        }?.also { thumbnailCache.put(imagePath, it) }
    }
    val bitmap = cutout ?: fileBitmap

    val emoji = when (category) {
        "상의" -> "👕"
        "하의" -> "👖"
        "아우터" -> "🧥"
        "신발" -> "👟"
        "액세서리" -> "🎒"
        else -> "👗"
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "의류 사진",
            contentScale = ContentScale.Crop,
            modifier = modifier.clip(RoundedCornerShape(10.dp))
        )
    } else {
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Text(text = emoji, fontSize = 20.sp)
        }
    }
}

/** 오려 낸 옷이 어두우면 밝은 바탕, 밝으면 어두운 바탕을 돌려준다. 옷 픽셀(불투명한 곳)의 평균 밝기로 정한다. */
private fun thumbnailBackdrop(cutout: Bitmap?): Color {
    val light = Color(0xFFE8E8F0)
    val dark = Color(0xFF3A3A4E)
    if (cutout == null || cutout.width == 0 || cutout.height == 0) return dark
    val small = Bitmap.createScaledBitmap(cutout, 16, 16, true)
    var sum = 0.0
    var count = 0
    for (y in 0 until small.height) {
        for (x in 0 until small.width) {
            val p = small.getPixel(x, y)
            if ((p ushr 24) < 128) continue
            sum += (0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF)) / 255.0
            count++
        }
    }
    if (small !== cutout) small.recycle()
    return if (count > 0 && sum / count < 0.45) light else dark
}

private fun saveBitmapToFile(context: Context, bitmap: Bitmap): String? {
    return try {
        val file = com.jeoninhighschool.vstyle.data.ClosetStorage.newPhotoFile(context.filesDir, "jpg")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        }
        file.absolutePath
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }
}

/** 스포이트로 찍은 한 점. [at]은 화면 위의 눌린 좌표다. */
private data class PickedColor(val banner: String, val spoken: String, val at: Offset = Offset.Zero)

/** (cx, cy) 둘레 9x9 픽셀의 평균 색으로 이름을 정한다. 한 픽셀만 보면 잡음에 흔들린다. */
private fun sampleColor(bitmap: Bitmap, cx: Int, cy: Int): PickedColor {
    val x0 = (cx - 4).coerceIn(0, bitmap.width - 1)
    val x1 = (cx + 4).coerceIn(0, bitmap.width - 1)
    val y0 = (cy - 4).coerceIn(0, bitmap.height - 1)
    val y1 = (cy + 4).coerceIn(0, bitmap.height - 1)
    var r = 0L; var g = 0L; var b = 0L; var n = 0
    for (y in y0..y1) for (x in x0..x1) {
        val pixel = bitmap.getPixel(x, y)
        r += (pixel shr 16) and 0xFF; g += (pixel shr 8) and 0xFF; b += pixel and 0xFF
        n++
    }
    val red = (r / n).toInt(); val green = (g / n).toInt(); val blue = (b / n).toInt()
    val named = ColorNamer.name(red, green, blue)
    val brightness = ((0.299 * red + 0.587 * green + 0.114 * blue) / 255.0 * 100).toInt()
    val word = ColorTone.brightnessWord(brightness)
    return PickedColor(
        banner = "🎯 $word ${named.detail}\n큰 분류 ${named.tag} · 명도 ${brightness}% · RGB $red, $green, $blue",
        spoken = "$word ${named.detail}입니다."
    )
}
