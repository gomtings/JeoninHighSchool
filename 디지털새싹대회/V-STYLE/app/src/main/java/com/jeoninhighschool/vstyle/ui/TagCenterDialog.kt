package com.jeoninhighschool.vstyle.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.Settings
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jeoninhighschool.vstyle.ai.ClothingProfile
import com.jeoninhighschool.vstyle.community.ApiResult
import com.jeoninhighschool.vstyle.community.CommunityApi
import com.jeoninhighschool.vstyle.community.TagRequestSummary
import com.jeoninhighschool.vstyle.data.ClothingItem
import com.jeoninhighschool.vstyle.tag.NfcTagManager
import com.jeoninhighschool.vstyle.tag.TagCodec
import com.jeoninhighschool.vstyle.tag.TagRequestItem
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

private enum class TagTab(val label: String) {
    REQUEST("태그 신청"),
    REGISTER("태그에 등록"),
    SCAN("태그 스캔")
}

private data class TagTypeOption(val value: String, val label: String, val desc: String)

private val TAG_TYPE_OPTIONS = listOf(
    TagTypeOption("both", "QR + NFC 세트", "시각·촉각 겸용"),
    TagTypeOption("nfc", "NFC 태그", "대기만 하면 인식"),
    TagTypeOption("qr", "QR 스티커", "카메라로 스캔")
)

@Composable
fun TagCenterDialog(
    viewModel: MainViewModel,
    community: CommunityApi?,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    speak: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val closetItems by viewModel.closetItems.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedItemIds.collectAsStateWithLifecycle()
    val pendingNfcWrite by viewModel.pendingNfcWriteItem.collectAsStateWithLifecycle()
    val lastTagNotice by viewModel.lastTagNotice.collectAsStateWithLifecycle()

    var activeTab by remember { mutableStateOf(TagTab.REQUEST) }

    LaunchedEffect(Unit) {
        speak("QR 및 NFC 태그 신청과 등록 화면입니다.")
    }

    LaunchedEffect(lastTagNotice) {
        val notice = lastTagNotice ?: return@LaunchedEffect
        if (notice.isSuccess) VStyleHaptics.actionConfirm(context) else VStyleHaptics.voiceStop(context)
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.cancelNfcWrite()
            viewModel.clearTagNotice()
        }
    }

    Dialog(
        onDismissRequest = {
            viewModel.cancelNfcWrite()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(p.bg),
            color = p.bg
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ScreenHeader(
                    title = "QR · NFC 태그",
                    backLabel = "닫기",
                    onBack = {
                        viewModel.cancelNfcWrite()
                        onDismiss()
                    }
                )

                // 상단 3개 탭
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TagTab.entries.forEach { tab ->
                        val isSelected = tab == activeTab
                        Surface(
                            onClick = {
                                VStyleHaptics.tabSelect(context)
                                activeTab = tab
                                if (tab != TagTab.REGISTER) viewModel.cancelNfcWrite()
                                speak("${tab.label} 화면")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .semantics {
                                    selected = isSelected
                                    role = Role.Tab
                                },
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) p.primary else p.card,
                            contentColor = if (isSelected) p.onPrimary else p.textMain,
                            border = BorderStroke(if (isSelected) 3.dp else 1.dp, if (isSelected) p.primary else p.border)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp)
                            ) {
                                Text(tab.label, fontSize = 13.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }

                // NFC / QR 읽기·쓰기 결과 배너
                lastTagNotice?.let { notice ->
                    val bg = if (notice.isSuccess) Accent.EmeraldBg else Color(0xFFFFF1F2)
                    val border = if (notice.isSuccess) Accent.Emerald else Accent.Rose
                    val textColor = if (notice.isSuccess) Accent.EmeraldDark else Color(0xFF881337)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        shape = RoundedCornerShape(16.dp),
                        color = bg,
                        border = BorderStroke(2.dp, border)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(notice.message, fontSize = 13.sp, fontWeight = FontWeight.Black, color = textColor)
                            notice.item?.let { foundItem ->
                                val isPicked = foundItem.id in selectedIds
                                BigButton(
                                    text = if (isPicked) "✓ 코디 선택됨 (누르면 해제)" else "👕 이 옷을 코디에 선택하기",
                                    onClick = { viewModel.toggleItemSelection(foundItem) },
                                    modifier = Modifier.fillMaxWidth(),
                                    container = if (isPicked) Accent.Indigo else Accent.Blue,
                                    fontSize = 13
                                )
                            }
                        }
                    }
                }

                when (activeTab) {
                    TagTab.REQUEST -> TagRequestTab(
                        closetItems = closetItems,
                        selectedIds = selectedIds,
                        community = community,
                        speak = speak
                    )
                    TagTab.REGISTER -> TagRegisterTab(
                        closetItems = closetItems,
                        selectedIds = selectedIds,
                        pendingNfcWrite = pendingNfcWrite,
                        onStartNfcWrite = viewModel::startNfcWrite,
                        onCancelNfcWrite = viewModel::cancelNfcWrite,
                        speak = speak
                    )
                    TagTab.SCAN -> TagScanTab(
                        hasCameraPermission = hasCameraPermission,
                        onRequestCameraPermission = onRequestCameraPermission,
                        onQrDecoded = { itemId ->
                            viewModel.handleScannedTagItem(itemId, source = "QR")
                        },
                        speak = speak
                    )
                }
            }
        }
    }
}

@Composable
private fun TagRequestTab(
    closetItems: List<ClothingItem>,
    selectedIds: Set<Long>,
    community: CommunityApi?,
    speak: (String) -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tagType by remember { mutableStateOf("both") }
    var pickedIds by remember(closetItems) {
        val initial = if (selectedIds.isNotEmpty()) {
            closetItems.filter { it.id in selectedIds }.map { it.id }
        } else {
            closetItems.map { it.id }
        }
        mutableStateOf(initial.take(50).toSet())
    }
    var recipientName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var memo by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var requests by remember { mutableStateOf<List<TagRequestSummary>>(emptyList()) }

    val chosenItems = remember(closetItems, pickedIds) {
        closetItems.filter { it.id in pickedIds }.take(50)
    }

    LaunchedEffect(community) {
        if (community != null) {
            when (val r = community.listTagRequests()) {
                is ApiResult.Ok -> requests = r.value
                else -> Unit
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StyleCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("🏷️ 실물 QR · NFC 태그 신청", fontSize = 17.sp, fontWeight = FontWeight.Black, color = p.textMain)
                Text(
                    "선택한 옷의 이름·식별번호가 미리 기록된 QR 스티커·NFC 태그를 배송해 드립니다. 받으신 뒤 바로 옷에 붙여 사용하세요.",
                    fontSize = 13.sp,
                    color = p.textSub
                )

                Text("1. 태그 종류 선택", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TAG_TYPE_OPTIONS.forEach { option ->
                        val isSelected = tagType == option.value
                        Surface(
                            onClick = {
                                VStyleHaptics.optionSelect(context)
                                tagType = option.value
                                speak("${option.label} 선택됨")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .semantics {
                                    selected = isSelected
                                    role = Role.RadioButton
                                    contentDescription = "${option.label}, ${option.desc}"
                                },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) Accent.Blue else p.bg,
                            contentColor = if (isSelected) Color.White else p.textMain,
                            border = BorderStroke(if (isSelected) 3.dp else 1.dp, if (isSelected) Accent.Blue else p.border)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text((if (isSelected) "✓ " else "") + option.label, fontSize = 12.sp, fontWeight = FontWeight.Black)
                                Text(option.desc, fontSize = 11.sp, color = if (isSelected) Color.White.copy(alpha = 0.9f) else p.textSub)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("2. 태그로 받을 옷 선택 (${chosenItems.size}벌)", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain)
                    if (closetItems.isNotEmpty()) {
                        Row {
                            TextButton(onClick = {
                                VStyleHaptics.optionSelect(context)
                                pickedIds = closetItems.take(50).map { it.id }.toSet()
                                speak("전체 ${pickedIds.size}벌 선택됨")
                            }) { Text("전체 선택") }
                            TextButton(onClick = {
                                VStyleHaptics.btnRelease(context)
                                pickedIds = emptySet()
                                speak("선택 해제됨")
                            }) { Text("해제") }
                        }
                    }
                }

                if (closetItems.isEmpty()) {
                    Text(
                        "옷장에 등록된 옷이 없습니다. 먼저 옷장에 옷을 등록한 뒤 태그를 신청해 주세요.",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent.Rose
                    )
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 2.dp)
                    ) {
                        itemsIndexed(closetItems, key = { _, it -> it.id }) { index, item ->
                            val isPicked = item.id in pickedIds
                            val itemName = ClothingProfile.shortSpeechName(item)
                            Surface(
                                onClick = {
                                    if (isPicked) {
                                        VStyleHaptics.btnRelease(context)
                                        pickedIds = pickedIds - item.id
                                        speak("$itemName 제외됨")
                                    } else {
                                        if (pickedIds.size >= 50) {
                                            speak("한 번에 최대 50벌까지만 선택할 수 있습니다.")
                                        } else {
                                            VStyleHaptics.optionSelect(context)
                                            pickedIds = pickedIds + item.id
                                            speak("$itemName 포함됨")
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = if (isPicked) Accent.Indigo else p.bg,
                                contentColor = if (isPicked) Color.White else p.textMain,
                                border = BorderStroke(if (isPicked) 3.dp else 1.dp, if (isPicked) Accent.Indigo else p.border),
                                modifier = Modifier.semantics {
                                    selected = isPicked
                                    role = Role.Checkbox
                                }
                            ) {
                                Text(
                                    text = (if (isPicked) "✓ " else "") + "#${index + 1} $itemName",
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = recipientName,
                    onValueChange = { recipientName = it },
                    label = { Text("수령인 이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("연락처 (예: 010-1234-5678)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("배송 주소 (우편번호·상세주소 포함)") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("요청 메모 (선택, 예: 점자 안내 스티커 희망)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = consent,
                            role = Role.Checkbox,
                            onValueChange = {
                                consent = it
                                if (it) VStyleHaptics.optionSelect(context) else VStyleHaptics.btnRelease(context)
                            }
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = consent, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "태그 사전 등록 및 배송을 위해 이름·연락처·주소와 선택한 옷 목록(이름·종류·식별번호)을 서버에 저장하는 데 동의합니다.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = p.textMain
                    )
                }

                feedback?.let { (ok, msg) ->
                    Text(
                        text = msg,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black,
                        color = if (ok) Accent.EmeraldDark else Accent.Rose,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }

                BigButton(
                    text = if (submitting) "신청 접수 중..." else "📩 ${chosenItems.size}벌 QR · NFC 태그 신청하기",
                    onClick = {
                        if (submitting) return@BigButton
                        val error = TagCodec.validateTagRequest(recipientName, phone, address, memo, chosenItems.size, consent)
                        if (error != null) {
                            feedback = false to error
                            VStyleHaptics.voiceStop(context)
                            speak(error)
                            return@BigButton
                        }
                        if (community == null) {
                            val msg = "신청 서버 주소(COMMUNITY_BASE_URL)가 연결되지 않았습니다. '태그에 등록'과 '태그 스캔'은 오프라인에서도 바로 쓸 수 있어요."
                            feedback = false to msg
                            VStyleHaptics.voiceStop(context)
                            speak(msg)
                            return@BigButton
                        }
                        val payloadItems = chosenItems.map {
                            TagRequestItem(
                                id = it.id,
                                category = it.category,
                                label = ClothingProfile.shortSpeechName(it).take(80)
                            )
                        }
                        submitting = true
                        scope.launch {
                            val result = community.submitTagRequest(
                                tagType = tagType,
                                items = payloadItems,
                                recipientName = recipientName,
                                phone = phone,
                                address = address,
                                memo = memo,
                                consent = consent
                            )
                            submitting = false
                            when (result) {
                                is ApiResult.Ok -> {
                                    requests = listOf(result.value) + requests
                                    recipientName = ""
                                    phone = ""
                                    address = ""
                                    memo = ""
                                    consent = false
                                    val msg = "✅ 태그 신청이 접수되었습니다. (접수번호 #${result.value.id})"
                                    feedback = true to msg
                                    VStyleHaptics.actionConfirm(context)
                                    speak("태그 신청이 접수되었습니다.")
                                }
                                is ApiResult.Rejected -> {
                                    feedback = false to result.message
                                    VStyleHaptics.voiceStop(context)
                                    speak(result.message)
                                }
                                is ApiResult.Failed -> {
                                    feedback = false to result.message
                                    VStyleHaptics.voiceStop(context)
                                    speak(result.message)
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    container = Accent.Blue
                )
            }
        }

        if (requests.isNotEmpty()) {
            StyleCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("📋 내 신청 내역", fontSize = 15.sp, fontWeight = FontWeight.Black, color = p.textMain)
                    requests.forEach { req ->
                        val typeLabel = when (req.tagType) {
                            "qr" -> "QR 스티커"
                            "nfc" -> "NFC 태그"
                            else -> "QR + NFC 세트"
                        }
                        val statusLabel = when (req.status) {
                            "shipped" -> "발송 완료"
                            "cancelled" -> "취소됨"
                            else -> "접수 대기"
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = p.bg,
                            border = BorderStroke(1.dp, p.border)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("#${req.id} · $typeLabel ${req.quantity}개", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain)
                                    if (req.createdAt.isNotBlank()) {
                                        Text(req.createdAt, fontSize = 11.sp, color = p.textSub)
                                    }
                                }
                                Pill(statusLabel, Accent.SkyBg, Accent.SkyDark)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TagRegisterTab(
    closetItems: List<ClothingItem>,
    selectedIds: Set<Long>,
    pendingNfcWrite: ClothingItem?,
    onStartNfcWrite: (ClothingItem) -> Unit,
    onCancelNfcWrite: () -> Unit,
    speak: (String) -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    if (closetItems.isEmpty()) {
        StyleCard(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "옷장에 등록된 옷이 없습니다.\n먼저 옷을 촬영하거나 직접 등록한 뒤 태그에 연결해 주세요.",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.textSub
                )
            }
        }
        return
    }

    var targetItem by remember(closetItems) {
        mutableStateOf(closetItems.firstOrNull { it.id in selectedIds } ?: closetItems.first())
    }
    val targetName = ClothingProfile.shortSpeechName(targetItem)
    val payload = remember(targetItem.id) { TagCodec.encodeItemUri(targetItem.id) }
    val qrBitmap = remember(payload) { TagCodec.generateQrBitmap(payload, 512) }
    var nfcAvailability by remember { mutableStateOf(NfcTagManager.availability(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                nfcAvailability = NfcTagManager.availability(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("1. 태그에 연결할 옷 고르기", fontSize = 14.sp, fontWeight = FontWeight.Black, color = p.textMain)

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp)
        ) {
            itemsIndexed(closetItems, key = { _, it -> it.id }) { index, item ->
                val isSelected = item.id == targetItem.id
                val itemName = ClothingProfile.shortSpeechName(item)
                Surface(
                    onClick = {
                        VStyleHaptics.optionSelect(context)
                        targetItem = item
                        if (pendingNfcWrite != null && pendingNfcWrite.id != item.id) {
                            onCancelNfcWrite()
                        }
                        speak("${index + 1}번 ${itemName} 선택됨")
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) Accent.Indigo else p.card,
                    contentColor = if (isSelected) Color.White else p.textMain,
                    border = BorderStroke(if (isSelected) 3.dp else 1.dp, if (isSelected) Accent.Indigo else p.border),
                    modifier = Modifier.semantics {
                        selected = isSelected
                        role = Role.RadioButton
                    }
                ) {
                    Text(
                        text = (if (isSelected) "✓ " else "") + "#${index + 1} $itemName",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Black
                    )
                }
            }
        }

        // NFC 쓰기 카드
        StyleCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("2. NFC 태그에 기록하기", fontSize = 16.sp, fontWeight = FontWeight.Black, color = p.textMain)
                when (nfcAvailability) {
                    NfcTagManager.Availability.UNSUPPORTED -> {
                        Text("이 기기는 NFC 기능을 지원하지 않아 QR 코드만 사용할 수 있습니다.", fontSize = 13.sp, color = p.textSub)
                    }
                    NfcTagManager.Availability.DISABLED -> {
                        Text("기기의 NFC 기능이 꺼져 있습니다. NFC를 켜면 태그에 옷 정보를 기록할 수 있어요.", fontSize = 13.sp, color = Accent.Rose, fontWeight = FontWeight.Bold)
                        BigButton(
                            text = "⚙️ NFC 설정 열기",
                            onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            container = Accent.Amber,
                            content = Color.Black
                        )
                    }
                    NfcTagManager.Availability.READY -> {
                        val isWaiting = pendingNfcWrite?.id == targetItem.id
                        Text(
                            if (isWaiting) "📡 휴대폰 뒷면에 빈 NFC 태그를 대 주세요. ($targetName 기록 중)"
                            else "버튼을 누른 뒤 옷걸이 NFC 태그를 휴대폰 뒷면에 대면 '${targetName}' 정보가 저장됩니다.",
                            fontSize = 13.sp,
                            color = p.textSub
                        )
                        BigButton(
                            text = if (isWaiting) "⏹️ 쓰기 대기 취소" else "📡 NFC 태그에 쓰기",
                            onClick = {
                                if (isWaiting) onCancelNfcWrite() else onStartNfcWrite(targetItem)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            container = if (isWaiting) Color(0xFFB91C1C) else Accent.Blue
                        )
                    }
                }
            }
        }

        // QR 코드 생성·공유 카드
        StyleCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "3. '$targetName' QR 코드",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                    color = p.textMain,
                    modifier = Modifier.fillMaxWidth()
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    border = BorderStroke(2.dp, p.border)
                ) {
                    Image(
                        bitmap = qrBitmap.asImageBitmap(),
                        contentDescription = "$targetName QR 코드",
                        modifier = Modifier
                            .size(210.dp)
                            .padding(12.dp)
                    )
                }
                Text("식별 코드: $payload", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub)
                BigButton(
                    text = "🖨️ QR 이미지 공유 · 저장",
                    onClick = {
                        scope.launch {
                            shareQrBitmap(context, qrBitmap, targetItem.id, targetName)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    container = Accent.Indigo
                )
            }
        }
    }
}

@Composable
private fun TagScanTab(
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onQrDecoded: (Long) -> Unit,
    speak: (String) -> Unit
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StyleCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("📡 NFC 태그는 휴대폰 뒷면에 대면 바로 읽힙니다.", fontSize = 13.sp, fontWeight = FontWeight.Black, color = p.textMain)
                Text("📷 QR 스티커는 아래 카메라에 비춰 주세요.", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.textSub)
            }
        }

        if (!hasCameraPermission) {
            StyleCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("QR 태그를 스캔하려면 카메라 권한이 필요합니다.", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                    BigButton(
                        text = "카메라 권한 허용하기",
                        onClick = onRequestCameraPermission,
                        modifier = Modifier.fillMaxWidth(),
                        container = Accent.Blue
                    )
                }
            }
            return
        }

        val executor = remember { Executors.newSingleThreadExecutor() }
        var lastScannedId by remember { mutableLongStateOf(-1L) }
        var lastScannedAt by remember { mutableLongStateOf(0L) }

        DisposableEffect(Unit) {
            onDispose { executor.shutdown() }
        }

        fun bindQrCamera(previewView: PreviewView) {
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                var lastAnalyzed = 0L
                analysis.setAnalyzer(executor) { proxy ->
                    val now = System.currentTimeMillis()
                    if (now - lastAnalyzed < 350L) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    lastAnalyzed = now
                    try {
                        val yBytes = extractTightYPlane(proxy)
                        val decoded = TagCodec.decodeQrFromLuminance(yBytes, proxy.width, proxy.height)
                        val itemId = TagCodec.parseItemId(decoded)
                        if (itemId != null && (itemId != lastScannedId || now - lastScannedAt > 2500L)) {
                            lastScannedId = itemId
                            lastScannedAt = now
                            ContextCompat.getMainExecutor(context).execute {
                                onQrDecoded(itemId)
                            }
                        }
                    } finally {
                        proxy.close()
                    }
                }

                try {
                    provider.unbindAll()
                    provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }, ContextCompat.getMainExecutor(context))
        }

        LaunchedEffect(Unit) {
            speak("QR 또는 NFC 태그 스캔 화면입니다. 카메라에 QR 코드를 비추거나 뒷면에 NFC 태그를 대 주세요.")
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }.also { bindQrCamera(it) }
                },
                update = { },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private fun extractTightYPlane(proxy: ImageProxy): ByteArray {
    val plane = proxy.planes[0]
    val buffer = plane.buffer
    val width = proxy.width
    val height = proxy.height
    val rowStride = plane.rowStride
    val out = ByteArray(width * height)
    if (rowStride == width) {
        buffer.get(out, 0, out.size)
    } else {
        for (row in 0 until height) {
            buffer.position(row * rowStride)
            buffer.get(out, row * width, width)
        }
    }
    return out
}

private suspend fun shareQrBitmap(context: Context, bitmap: Bitmap, itemId: Long, itemName: String) {
    val uri = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "qr").apply { mkdirs() }
        val file = File(dir, "vstyle_item_$itemId.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, "V-STYLE 옷 QR 태그 - $itemName")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "QR 코드 공유 · 인쇄"))
}
