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

/** 분석·다운로드 실패의 버전·요청 주소·원인 및 억제된 예외까지 동일한 보고서로 만듭니다. */
fun downloadErrorReport(throwable: Throwable, url: String): String =
    App.getVersionReport() + "\nURL: $url\n\n" + throwable.stackTraceToString()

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
