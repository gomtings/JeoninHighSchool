package com.jeoninhighschool.vstyle.ui

import kotlinx.coroutines.delay
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 홈의 "가족 공유" 카드를 누르면 나오는 창. 처음 쓰기 전에 필요한 준비(문자 보내기 권한, 받는 사람)를 한곳에서 마치게 한다.
 * 권한 창은 음성으로 허용할 수 없으므로, 코디를 보내는 도중에 갑자기 띄우지 않고 여기서 미리 허용하게 한다.
 * 준비가 끝나면 코디 보내기·받은 의견 보기를 고른다.
 */
@Composable
fun ShareHubDialog(
    smsSupported: Boolean,
    smsGranted: Boolean,
    contactsGranted: Boolean,
    recipientCount: Int,
    /** 지금 보낼 코디(추천 결과)가 있는지. 없으면 보내기 대신 코디 추천받기로 안내한다. */
    hasOutfit: Boolean,
    onGoRecommend: () -> Unit,
    onRequestSms: () -> Unit,
    onRequestContacts: () -> Unit,
    onSend: () -> Unit,
    onReadInbox: () -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    // 받는 사람이 없어도 연락처 권한이 있으면 "엄마에게 공유해줘"처럼 이름으로 찾아 보낼 수 있다
    val ready = smsSupported && smsGranted && (recipientCount > 0 || contactsGranted)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("가족 공유", fontWeight = FontWeight.Black, modifier = Modifier.semantics { heading() }) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    if (ready) "가족이나 지인에게 지금 코디를 문자로 보내고, 웹에서 남긴 의견을 받아 볼 수 있어요."
                    else "코디를 문자로 보내려면 먼저 아래 준비를 마쳐 주세요. 한 번만 하면 이후에는 음성으로 바로 쓸 수 있어요.",
                    fontSize = 13.sp
                )

                if (!smsSupported) {
                    Text("❌ 이 기기는 문자를 보낼 수 없어요. 의견 보기만 쓸 수 있어요.", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                } else {
                    // ① 문자 보내기 권한
                    if (smsGranted) {
                        Text("✅ ① 문자 보내기 권한: 허용됨", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text("① 문자 보내기 권한이 필요해요. 코디를 보낼 때만, 내가 확인한 사람에게만 문자를 보냅니다.", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = onRequestSms,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).speakAs("문자 보내기 허용하기")
                        ) { Text("🔐 문자 보내기 허용하기", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    }
                    // ② 받는 사람
                    if (recipientCount > 0) {
                        Text("✅ ② 받는 사람: ${recipientCount}명 등록됨", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    } else if (contactsGranted) {
                        Text("✅ ② 등록한 사람은 없지만, 이름을 말하면 연락처에서 찾아요.", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text("② 코디를 받을 가족이나 지인을 한 명 이상 등록해 주세요. 연락처에서 골라 넣을 수 있어요.", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = { onDismiss(); onOpenSettings() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).speakAs("받는 사람 등록하러 가기")
                        ) { Text("👪 받는 사람 등록하러 가기", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    }
                }

                if (smsSupported && !contactsGranted) {
                    Text(
                        "③ (선택) 연락처에서 이름으로 찾기: \"엄마에게 공유해줘\"처럼 말하면 연락처에서 그 이름을 찾아요. " +
                            "말한 이름과 맞는 사람만 잠깐 읽고, 연락처를 저장하거나 서버로 보내지 않아요.",
                        fontSize = 14.sp, fontWeight = FontWeight.Bold
                    )
                    OutlinedButton(
                        onClick = onRequestContacts,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).speakAs("연락처 읽기 허용하기")
                    ) { Text("📇 연락처 읽기 허용 (선택)", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                } else if (smsSupported) {
                    Text("✅ ③ 연락처에서 이름으로 찾기: 허용됨", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }

                if (ready && hasOutfit) {
                    Button(
                        onClick = { onDismiss(); onSend() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).speakAs("지금 코디를 가족에게 문자로 보내기")
                    ) { Text("👪 지금 코디 문자로 보내기", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                } else if (ready) {
                    Text("✨ 보낼 코디가 아직 없어요. 먼저 AI 코디에서 코디를 추천받아 주세요.", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Button(
                        onClick = { onDismiss(); onGoRecommend() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).speakAs("코디 추천받으러 가기")
                    ) { Text("✨ 코디 추천받으러 가기", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }
                Button(
                    onClick = { onDismiss(); onReadInbox() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).speakAs("받은 의견 보기")
                ) { Text("💬 받은 의견 보기", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                if (recipientCount > 0 || !smsSupported) {
                    OutlinedButton(
                        onClick = { onDismiss(); onOpenSettings() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).speakAs("받는 사람 설정하기")
                    ) { Text("⚙️ 받는 사람 설정", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp).speakAs("닫기")) {
                Text("닫기", fontSize = 15.sp)
            }
        }
    )
}

/**
 * 보낼 코디가 없을 때 AI 코디로 옮기기 전에 알려 주는 창. 어디로 왜 가는지, 끝나면 무엇이 이어지는지를 먼저 말해 준다.
 * (말로도 읽어 주므로 화면을 못 보는 사용자도 같은 안내를 듣는다)
 */
@Composable
fun ShareNeedOutfitDialog(
    onGo: () -> Unit,
    onDismiss: () -> Unit,
    /** 안내를 다 읽어 준 뒤 이 초만큼 기다렸다가 저절로 이동한다. null이면 저절로 이동하지 않는다(화면 읽기 프로그램을 쓰는 경우). */
    autoGoSeconds: Int? = null,
    /** 앱이 지금 말하는 중인지. 안내를 읽는 동안에는 세지 않는다. */
    isSpeaking: Boolean = false
) {
    var left by remember { mutableIntStateOf(autoGoSeconds ?: 0) }
    LaunchedEffect(autoGoSeconds, isSpeaking) {
        if (autoGoSeconds == null || isSpeaking) return@LaunchedEffect
        left = autoGoSeconds
        while (left > 0) {
            delay(1000)
            left--
        }
        onGo()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("보낼 코디가 아직 없어요", fontWeight = FontWeight.Black, modifier = Modifier.semantics { heading() }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(SHARE_NEED_OUTFIT_MESSAGE, fontSize = 14.sp)
                if (autoGoSeconds != null) {
                    Text(
                        if (isSpeaking) "안내가 끝나면 저절로 이동해요. 원하지 않으면 \"나중에\"를 눌러 주세요."
                        else "${left}초 뒤 저절로 이동해요. 원하지 않으면 \"나중에\"를 눌러 주세요.",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onGo,
                modifier = Modifier.heightIn(min = 52.dp).speakAs("AI 코디로 이동하기")
            ) { Text("✨ AI 코디로 이동", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp).speakAs("나중에 하기")) {
                Text("나중에", fontSize = 15.sp)
            }
        }
    )
}

/** [ShareNeedOutfitDialog]의 안내 문장. 열릴 때 말로도 읽어 준다. */
const val SHARE_NEED_OUTFIT_MESSAGE =
    "가족에게 보낼 코디가 아직 없어서 AI 코디 화면으로 이동해요. 먼저 입을 상황을 고르고 코디를 추천받으면, 추천이 끝난 뒤 앱이 가족에게 보낼지 물어볼게요."
