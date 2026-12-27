// 二改新增：听视频本地 LRC 文件选择（Android 用系统文件选择器，桌面端不提供）
package dev.bilby.ui

import androidx.compose.runtime.Composable

/** 二改新增：用户从系统文件选择器选中的 LRC 文件。 */
class LocalLrcPick(
    val fileName: String,
    val bytes: ByteArray,
)

/**
 * 二改新增：选择本地 LRC 文件。
 *
 * [available] 为 false 时表示当前平台不提供（桌面端），听视频不显示本地 LRC 入口。
 * 选中或失败的结果通过 [onPick]/[onError] 回调，由调用方保存到自己的状态。
 */
class LocalLrcPicker(
    val available: Boolean,
    private val launchAction: () -> Unit,
) {
    fun launch() = launchAction()
}

/** 二改新增：组合里的本地 LRC 选择器；桌面端返回不可用实现。 */
@Composable
expect fun rememberLocalLrcPicker(
    onPick: (LocalLrcPick) -> Unit,
    onError: () -> Unit,
): LocalLrcPicker
