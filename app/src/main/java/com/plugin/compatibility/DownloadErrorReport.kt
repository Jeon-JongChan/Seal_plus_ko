package com.plugin.compatibility

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.junkfood.seal.App
import com.junkfood.seal.R
import com.junkfood.seal.ui.common.HapticFeedback.longPressHapticFeedback
import com.junkfood.seal.util.makeToast

/** 백업에서 복원한 오류 본문을 원본 대기열 계약(`Throwable`)으로 전달하기 위한 래퍼입니다. */
internal class RestoredErrorThrowable(val detail: String) : Throwable(detail)

private const val LEGACY_RESTORED_ERROR_MESSAGE =
    "앱 재시작 전 발생한 오류입니다. 이전 백업에 원인이 저장되지 않았습니다. 재시도하거나 항목을 삭제한 뒤 다시 다운로드해 주세요."

/** 구버전 백업 역직렬화가 기본 생성자로 만든 빈 `Throwable`인지 판별합니다. */
internal fun isBackupDeserializationThrowable(throwable: Throwable): Boolean =
    throwable.javaClass == Throwable::class.java &&
        throwable.message == null &&
        throwable.cause == null &&
        throwable.suppressedExceptions.isEmpty() &&
        throwable.stackTrace.any { frame ->
            frame.className.contains("PluginTaskBackup") ||
                frame.className.contains("PluginTask\$DownloadState\$Error\$\$serializer")
        }

/** 저장된 오류 본문과 런타임 예외 중 사용자에게 보여줄 실제 오류 내용을 결정합니다. */
internal fun errorReportBody(throwable: Throwable, detail: String = ""): String = when {
    detail.isNotBlank() -> detail
    throwable is RestoredErrorThrowable && throwable.detail.isNotBlank() -> throwable.detail
    isBackupDeserializationThrowable(throwable) -> LEGACY_RESTORED_ERROR_MESSAGE
    else -> throwable.stackTraceToString()
}

/** 분석·다운로드 실패의 버전·요청 주소·원인 및 억제된 예외까지 동일한 보고서로 만듭니다. */
fun downloadErrorReport(throwable: Throwable, url: String, detail: String = ""): String =
    App.getVersionReport() + "\nURL: $url\n\n" + errorReportBody(throwable, detail)

/** 화면에서 읽는 보고서 그대로 선택·스크롤·전체 복사할 수 있는 공통 팝업입니다. */
@Composable
fun DownloadErrorReportDialog(report: String, onDismissRequest: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val view = LocalView.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(R.string.loc_report_preview_title)) },
        text = {
            SelectionContainer {
                Text(
                    text = report,
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                view.longPressHapticFeedback()
                clipboard.setText(AnnotatedString(report))
                context.makeToast(R.string.error_copied)
            }) { Text(stringResource(android.R.string.copy)) }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) { Text(stringResource(R.string.confirm)) }
        },
    )
}
