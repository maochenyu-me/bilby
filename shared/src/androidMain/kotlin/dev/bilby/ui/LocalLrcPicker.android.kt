// 二改新增：Android 系统文件选择器读取 .lrc 文件，无需存储权限
package dev.bilby.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 二改新增：单文件读取上限（4 MB 字节，覆盖 500k 字符的 UTF-8 文件并留出余量）。 */
private const val MAX_LOCAL_LRC_BYTES = 4 * 1024 * 1024

@Composable
actual fun rememberLocalLrcPicker(
    onPick: (LocalLrcPick) -> Unit,
    onError: () -> Unit,
): LocalLrcPicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnPick by rememberUpdatedState(onPick)
    val latestOnError by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { readLrcFile(context, uri) } }.getOrNull()
            if (result != null) latestOnPick(result) else latestOnError()
        }
    }
    return remember(launcher, latestOnPick, latestOnError) {
        LocalLrcPicker(
            available = true,
            launchAction = {
                // 不限定 MIME：部分文档提供方会把 .lrc 标成 text/plain 或 application/octet-stream。
                runCatching { launcher.launch(arrayOf("*/*")) }.onFailure { latestOnError() }
            },
        )
    }
}

/** 二改新增：从 SAF Uri 读取文件名与字节；超过上限或读不到时返回 null。 */
private fun readLrcFile(context: Context, uri: Uri): LocalLrcPick? {
    val name = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "lyrics.lrc"
    val input = context.contentResolver.openInputStream(uri) ?: return null
    input.use { stream ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_LOCAL_LRC_BYTES) return null
            out.write(buffer, 0, read)
        }
        return LocalLrcPick(fileName = name, bytes = out.toByteArray())
    }
}

/** 二改新增：读取文件展示名（不依赖文件扩展名）。 */
private fun queryDisplayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else {
                null
            }
        }
    }.getOrNull()
