package com.jeoninhighschool.vstyle.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import com.jeoninhighschool.vstyle.ai.ColorTone
import com.jeoninhighschool.vstyle.ui.theme.Accent
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.ai.ClothingProfile
import com.jeoninhighschool.vstyle.community.CommunityApi
import com.jeoninhighschool.vstyle.data.ClothingItem

@Composable
fun ClosetScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onRegister: () -> Unit,
    onRecommendSelected: () -> Unit = {},
    community: CommunityApi? = null,
    hasCameraPermission: Boolean = true,
    onRequestCameraPermission: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showEditPick by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var showTagCenter by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ClothingItem?>(null) }
    val closetItems by viewModel.closetItems.collectAsStateWithLifecycle()
    val visibleItems by viewModel.visibleClosetItems.collectAsStateWithLifecycle()
    val closetSearch by viewModel.closetSearch.collectAsStateWithLifecycle()
    var queryText by remember { mutableStateOf("") }
    val selectedIds by viewModel.selectedItemIds.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ClosetTab.ALL) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section 1: Header (index.html 옷장 상단)
        item {
            ClosetHeader(
                count = closetItems.size,
                onBack = onBack,
                onRegister = { showAdd = true },
                onEdit = {
                    if (closetItems.isEmpty()) {
                        viewModel.speechManager.speak("수정할 옷이 없습니다. 먼저 옷을 등록해 주세요.")
                    } else {
                        viewModel.speechManager.speak("수정할 옷을 선택해 주세요.")
                        showEditPick = true
                    }
                }
            )
        }

        // Section 1-2: Search (음성: "파란 청바지 찾아줘" / 직접 입력)
        item {
            Column {
                OutlinedTextField(
                    value = queryText,
                    onValueChange = { queryText = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("옷 검색 (예: 파란 청바지, 검정 아우터)") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { viewModel.searchCloset(queryText) })
                )
                closetSearch?.let { search ->
                    val condition = (if (search.relaxed) search.filter.withoutTags() else search.filter).describe()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (search.relaxed) {
                                "'$condition' ${visibleItems.size}벌 (태그 조건 제외)"
                            } else {
                                "'$condition' ${visibleItems.size}벌"
                            },
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        TextButton(onClick = {
                            queryText = ""
                            viewModel.clearClosetSearch()
                        }) {
                            Text("검색 해제")
                        }
                    }
                }
            }
        }

        // Section 2: Registered Clothes List
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "등록된 내 옷 목록",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 22.sp,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "옷을 누르면 코디에 쓸 옷으로 선택돼요. 한 번 더 누르면 해제돼요.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = LocalPalette.current.textSub
                )
            }
        }

        // 종류별 탭. 탭을 바꿔도 선택한 옷은 그대로 유지된다
        item {
            ScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 0.dp) {
                ClosetTab.entries.forEach { entry ->
                    val count = entry.filter(visibleItems).size
                    Tab(
                        selected = entry == tab,
                        onClick = {
                            tab = entry
                            viewModel.speechManager.speak("${entry.label} 탭, ${count}벌")
                        },
                        text = { Text("${entry.label} ($count)", fontSize = 13.sp, lineHeight = 18.sp) }
                    )
                }
            }
        }

        val tabItems = tab.filter(visibleItems)
        if (tabItems.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (closetSearch != null) {
                                "조건에 맞는 옷이 없습니다."
                            } else if (closetItems.isNotEmpty()) {
                                "${tab.label}이(가) 아직 없어요."
                            } else {
                                "아직 옷장에 옷이 없습니다.\n위쪽의 [옷 등록하기]를 눌러 옷을 등록해 주세요!"
                            },
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = Color.Gray
                        )
                    }
                }
            }
        } else {
            if (selectedIds.isNotEmpty()) {
                item {
                    val selectedSummary = closetItems
                        .filter { it.id in selectedIds }
                        .take(3)
                        .joinToString(", ") { ClothingProfile.shortSpeechName(it) }
                    StyleCard(
                        modifier = Modifier.fillMaxWidth(),
                        border = Accent.Indigo,
                        borderWidth = 2.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${selectedIds.size}벌 선택됨" + if (selectedSummary.isNotEmpty()) " ($selectedSummary)" else "",
                                    modifier = Modifier.weight(1f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 18.sp,
                                    color = LocalPalette.current.textMain
                                )
                                TextButton(onClick = {
                                    VStyleHaptics.btnRelease(context)
                                    viewModel.clearItemSelection()
                                }) {
                                    Text("선택 해제")
                                }
                            }
                            BigButton(
                                text = "✨ 선택한 ${selectedIds.size}벌로 코디 받기",
                                onClick = onRecommendSelected,
                                modifier = Modifier.fillMaxWidth(),
                                container = Accent.Indigo
                            )
                        }
                    }
                }
            }
            itemsIndexed(tabItems, key = { _, it -> it.id }) { index, item ->
                ClothingCard(
                    item = item,
                    index = index,
                    selected = item.id in selectedIds,
                    onToggleSelected = { viewModel.toggleItemSelection(item) },
                    onSpeak = {
                        viewModel.speechManager.speak(
                            listOfNotNull(
                                "${item.label}입니다.",
                                "종류는 ${item.category}, 색상은 ${ColorTone.describe(item.colorTag)}입니다.",
                                "착용 계절은 ${item.season}입니다.",
                                ClothingProfile.seasonText(item).takeIf { it != item.season }?.let { "AI 추천 기온은 ${it}입니다." },
                                ClothingProfile.materialSummary(item)?.let { "옷감은 ${it}입니다." },
                                ClothingProfile.feel(item)
                            ).joinToString(" ")
                        )
                    },
                    onEdit = { editing = item }
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton(
                    text = "🏷️ QR · NFC 태그 신청 / 등록",
                    onClick = { showTagCenter = true },
                    modifier = Modifier.fillMaxWidth(),
                    container = Accent.Blue
                )
                BigButton(
                    text = "홈 화면으로 이동",
                    onClick = onBack,
                    modifier = Modifier.fillMaxWidth(),
                    container = LocalPalette.current.border,
                    content = LocalPalette.current.textMain
                )
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    if (showAdd) {
        AddClothDialog(
            onCamera = { showAdd = false; onRegister() },
            onAlbum = viewModel::registerFromAlbum,
            onManual = viewModel::addManualItem,
            speak = { viewModel.speechManager.speak(it) },
            onDismiss = { showAdd = false }
        )
    }
    if (showEditPick) {
        EditPickDialog(
            items = closetItems,
            onPick = { showEditPick = false; editing = it },
            onDismiss = { showEditPick = false }
        )
    }
    editing?.let { target ->
        EditClothDialog(
            item = target,
            onSave = { viewModel.updateItemInCloset(it); editing = null },
            onDelete = { viewModel.deleteItemFromCloset(target); editing = null },
            speak = { viewModel.speechManager.speak(it) },
            onDismiss = { editing = null }
        )
    }
    if (showTagCenter) {
        TagCenterDialog(
            viewModel = viewModel,
            community = community,
            hasCameraPermission = hasCameraPermission,
            onRequestCameraPermission = onRequestCameraPermission,
            speak = { viewModel.speechManager.speak(it) },
            onDismiss = { showTagCenter = false }
        )
    }
}
