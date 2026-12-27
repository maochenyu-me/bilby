// 二改新增：桌面端不提供本地 LRC 文件选择
package dev.bilby.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberLocalLrcPicker(
    onPick: (LocalLrcPick) -> Unit,
    onError: () -> Unit,
): LocalLrcPicker = remember {
    LocalLrcPicker(available = false, launchAction = {})
}
