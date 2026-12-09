package com.jeoninhighschool.vstyle.ui

import com.jeoninhighschool.vstyle.share.ContactPick
import androidx.compose.ui.platform.LocalContext
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.app.Activity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.share.ShareRecipient
import com.jeoninhighschool.vstyle.share.formatKoreanMobile
import com.jeoninhighschool.vstyle.ui.theme.LocalPalette

/** 한 번에 등록할 수 있는 가족·지인 수. 음성으로 이름을 구분해 고르기 쉽도록 적게 둔다. */
internal const val MAX_SHARE_RECIPIENTS = 10

/**
 * 설정 > 가족·지인 공유. 코디를 문자로 보낼 사람과 문자 보내기 권한을 관리한다.
 * 전화번호는 이 기기에만 저장하고 서버로 보내지 않는다.
 */
@Composable
internal fun ShareSettingsSubPage(
    recipients: List<ShareRecipient>,
    smsSupported: Boolean,
    smsGranted: Boolean,
    onRequestSmsPermission: () -> Unit,
    onAdd: (name: String, number: String) -> Boolean,
    onRemove: (ShareRecipient) -> Unit,
    sharePhoto: Boolean,
    onSharePhotoChange: (Boolean) -> Unit,
    speak: (String) -> Unit,
    onBack: () -> Unit
) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    // 시스템 연락처 선택 창: 연락처 읽기 권한 없이, 사용자가 고른 한 사람의 이름과 번호만 받는다
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || uri == null) return@rememberLauncherForActivityResult
        val picked = ContactPick.read(context.contentResolver, uri)
        if (picked == null) {
            message = "연락처를 읽지 못했어요. 직접 입력해 주세요."
            speak("연락처를 읽지 못했어요. 직접 입력해 주세요.")
        } else {
            val (pickedName, pickedNumber) = picked
            val cleanName = pickedName.take(20)
            if (onAdd(cleanName, pickedNumber)) {
                message = "${cleanName}님을 추가했어요."
                speak("${cleanName}님을 추가했어요.")
            } else {
                message = "${cleanName}님의 번호가 휴대전화 번호가 아니거나 이미 등록되어 있어요."
                speak("${cleanName}님의 번호가 휴대전화 번호가 아니거나 이미 등록되어 있어요.")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ScreenHeader(title = "가족·지인 공유", backLabel = "설정 목록", onBack = onBack)

        SettingCard(title = "이렇게 동작해요", icon = "💌") {
            Text(
                "코디 추천 결과에서 \"코디 공유해 줘\"라고 말하면, 등록한 가족·지인에게 의견을 부탁하는 문자를 앱이 직접 보냅니다. " +
                    "보내기 전에 누구에게 보낼지 항상 음성으로 확인하고, \"아니요\"라고 하면 다시 물어봅니다. 멈추려면 \"취소\"라고 말해 주세요.",
                fontSize = 14.sp, fontWeight = FontWeight.Medium, color = p.textMain
            )
            Text(
                "전화번호는 이 기기에만 저장되고 서버로 보내지 않습니다. 문자 요금은 사용 중인 요금제에 따릅니다. 하루에 최대 10통까지 보낼 수 있어요.",
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSub
            )
        }

        SettingCard(
            title = "문자 보내기 권한",
            icon = "🔐",
            badge = when {
                !smsSupported -> "지원 안 됨"
                smsGranted -> "허용됨"
                else -> "필요"
            }
        ) {
            when {
                !smsSupported -> Text(
                    "이 기기는 문자를 보낼 수 없어요. 코디 공유 기능을 쓸 수 없습니다.",
                    fontSize = 14.sp, color = p.textMain
                )
                smsGranted -> Text("문자 보내기가 허용되어 있어요.", fontSize = 14.sp, color = p.textMain)
                else -> {
                    Text(
                        "코디를 문자로 보내려면 권한이 필요해요. 앱은 코디 공유 때만, 내가 확인한 사람에게만 문자를 보냅니다.",
                        fontSize = 14.sp, color = p.textMain
                    )
                    Button(
                        onClick = onRequestSmsPermission,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    ) { Text("문자 보내기 허용하기", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }

        SettingCard(title = "옷 사진", icon = "🖼️", badge = if (sharePhoto) "함께 보냄" else "글만") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .toggleable(
                        value = sharePhoto,
                        role = Role.Switch,
                        onValueChange = {
                            onSharePhotoChange(it)
                            speak(if (it) "코디를 보낼 때 옷 사진도 함께 보냅니다." else "코디를 보낼 때 옷 목록 글만 보냅니다.")
                        }
                    )
                    .speakAs("옷 사진도 함께 보내기")
                    .semantics { stateDescription = if (sharePhoto) "켜짐" else "꺼짐" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("옷 사진도 함께 보내기", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.textMain, modifier = Modifier.weight(1f))
                Switch(checked = sharePhoto, onCheckedChange = null)
            }
            Text(
                "켜면 코디에 쓰인 옷 사진을 한 장으로 합쳐 함께 보여 줘요. 사진은 링크를 연 사람만 볼 수 있고, 링크를 닫거나 기한이 지나면 서버에서 지워집니다. 끄면 옷 이름만 보내요.",
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSub
            )
        }

        SettingCard(title = "받는 사람", icon = "👪", badge = "${recipients.size}/${MAX_SHARE_RECIPIENTS}명") {
            if (recipients.isEmpty()) {
                Text("아직 등록한 사람이 없어요. 아래에서 연락처에서 고르거나 이름과 휴대전화 번호를 직접 추가해 주세요.", fontSize = 14.sp, color = p.textSub)
            }
            recipients.forEach { r ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f).speakAs("${r.name}, ${formatKoreanMobile(r.number).replace("-", " ")}")) {
                        Text(r.name, fontSize = 16.sp, fontWeight = FontWeight.Black, color = p.textMain)
                        Text(formatKoreanMobile(r.number), fontSize = 13.sp, color = p.textSub)
                    }
                    OutlinedButton(
                        onClick = {
                            onRemove(r)
                            speak("${r.name}님을 목록에서 뺐어요.")
                        },
                        modifier = Modifier.heightIn(min = 48.dp).speakAs("${r.name} 삭제")
                    ) { Text("삭제", fontSize = 14.sp) }
                }
            }

            if (recipients.size < MAX_SHARE_RECIPIENTS) {
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = { contactPicker.launch(ContactPick.pickIntent()) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).speakAs("연락처에서 골라 추가하기")
                ) { Text("📇 연락처에서 골라 추가", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Text(
                    "연락처 전체를 읽지 않아요. 고른 한 사람의 이름과 번호만 이 기기에 저장해요.",
                    fontSize = 12.sp, fontWeight = FontWeight.Medium, color = p.textSub
                )
                Text("또는 직접 입력", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textMain)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(20) },
                    label = { Text("이름 (예: 엄마)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it.take(20) },
                    label = { Text("휴대전화 번호 (예: 010-1234-5678)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth()
                )
                message?.let { Text(it, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.textMain) }
                Button(
                    onClick = {
                        val cleanName = name.trim()
                        if (onAdd(cleanName, number)) {
                            message = "${cleanName}님을 추가했어요."
                            speak("${cleanName}님을 추가했어요.")
                            name = ""
                            number = ""
                        } else {
                            message = "이름과 휴대전화 번호를 확인해 주세요. 예: 010-1234-5678"
                            speak("이름과 휴대전화 번호를 확인해 주세요.")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) { Text("추가하기", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            } else {
                Text("등록할 수 있는 사람을 모두 채웠어요. 새로 추가하려면 먼저 삭제해 주세요.", fontSize = 13.sp, color = p.textSub)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
