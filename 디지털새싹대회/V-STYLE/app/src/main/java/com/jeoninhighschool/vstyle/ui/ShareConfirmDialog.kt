package com.jeoninhighschool.vstyle.ui

import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.share.ShareRecipient

/**
 * 토크백 같은 화면 읽기 프로그램을 쓸 때의 코디 공유 확인. 음성 대화 대신 버튼으로 고른다.
 * 토크백에서 버튼은 한 번 두드리면 읽어 주고 두 번 두드려야 눌리므로, 받는 사람 버튼을 누르는 것이 곧 "이 사람에게 보내겠다"는 확인이다.
 */
@Composable
fun ShareConfirmDialog(
    summary: String,
    recipients: List<ShareRecipient>,
    onSend: (ShareRecipient) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("코디를 문자로 보낼까요?", fontWeight = FontWeight.Black, modifier = Modifier.semantics { heading() }) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("내용: $summary", fontSize = 15.sp)
                Text("보낼 사람의 버튼을 두 번 두드리면 바로 문자가 갑니다. 보내지 않으려면 맨 아래 \"보내지 않기\"를 선택해 주세요.", fontSize = 13.sp)
                recipients.forEach { r ->
                    Button(
                        onClick = { onSend(r) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .speakAs("${r.name}님께 문자로 보내기. 번호 끝자리 ${r.number.takeLast(4).toCharArray().joinToString(" ")}")
                    ) { Text("${r.name}님께 보내기 (번호 끝 ${r.number.takeLast(4)})", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).speakAs("보내지 않기")
            ) { Text("보내지 않기", fontSize = 15.sp) }
        }
    )
}
