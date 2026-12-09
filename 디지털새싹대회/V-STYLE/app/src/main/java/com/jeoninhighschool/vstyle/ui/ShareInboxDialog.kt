package com.jeoninhighschool.vstyle.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jeoninhighschool.vstyle.community.ShareInbox

/**
 * 가족·지인이 남긴 의견 목록. 의견은 코디를 보낸 사람만 볼 수 있다.
 * [onHide]로 의견 하나를 숨기고, [onRevoke]로 링크를 닫아 더는 의견을 받지 않는다.
 */
@Composable
fun ShareInboxDialog(
    inbox: ShareInbox,
    onReadAloud: () -> Unit,
    onHide: (commentId: Long) -> Unit,
    onRevoke: (shareId: Long) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("받은 의견", fontWeight = FontWeight.Black) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (inbox.shares.isEmpty()) {
                    Text("공유한 코디가 아직 없어요. 코디 추천 뒤에 \"코디 공유해 줘\"라고 말해 보세요.", fontSize = 15.sp)
                }
                inbox.shares.forEachIndexed { index, share ->
                    if (index > 0) HorizontalDivider()
                    Text(share.summary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    if (share.comments.isEmpty()) {
                        Text(if (share.isOpen) "아직 받은 의견이 없어요." else "의견을 받는 기간이 끝났어요.", fontSize = 14.sp)
                    }
                    share.comments.forEach { c ->
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                (if (c.isNew) "● 새 의견 · " else "") + c.name.ifBlank { "가족·지인" },
                                fontSize = 13.sp, fontWeight = FontWeight.Black
                            )
                            val line = listOfNotNull(c.reaction?.takeIf { it.isNotBlank() }, c.content.trim().takeIf { it.isNotEmpty() })
                                .joinToString(" · ")
                            Text(line, fontSize = 15.sp)
                            TextButton(
                                onClick = { onHide(c.id) },
                                modifier = Modifier.heightIn(min = 48.dp).speakAs("이 의견 숨기기")
                            ) { Text("이 의견 숨기기", fontSize = 13.sp) }
                        }
                    }
                    if (share.isOpen) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                            TextButton(
                                onClick = { onRevoke(share.id) },
                                modifier = Modifier.heightIn(min = 48.dp).speakAs("이 공유 링크 닫기")
                            ) { Text("이 링크 닫기 (더는 의견을 받지 않아요)", fontSize = 13.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("닫기", fontSize = 15.sp) }
        },
        dismissButton = {
            TextButton(onClick = onReadAloud, modifier = Modifier.heightIn(min = 48.dp)) { Text("읽어 주기", fontSize = 15.sp) }
        }
    )
}
