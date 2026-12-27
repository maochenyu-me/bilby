// 二改新增：听视频本地 LRC 操作确认对话框（移除需二次确认）
package dev.bilby.ui.listen

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import dev.bilby.resources.Res
import dev.bilby.resources.action_cancel
import dev.bilby.resources.listen_lrc_remove_confirm
import dev.bilby.resources.listen_lrc_remove_message
import dev.bilby.stringResource

/** 二改新增：确认移除当前 P 的手动 LRC 文件。移除后回落到 B 站字幕或封面模式。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LocalLrcRemoveConfirmDialog(
    fileName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.listen_lrc_remove_confirm)) },
        text = { Text(stringResource(Res.string.listen_lrc_remove_message, fileName)) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(stringResource(Res.string.listen_lrc_remove_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.action_cancel))
            }
        },
    )
}
