package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.LayerData
import com.example.engine.ScriptResult
import com.example.ui.theme.CodeTextStyle
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioError
import com.example.ui.theme.StudioErrorDim
import com.example.ui.theme.StudioOnAmber
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioSuccess
import com.example.ui.theme.StudioSuccessDim
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioVoid
import com.example.ui.theme.StudioWarning
import com.example.ui.theme.StudioWarningDim

private val ExpressionSnippets = listOf(
    "Pendulum" to "rotationDeg = Math.sin(time * 2.8) * 14;\nty = Math.cos(time * 2.8) * 8;",
    "Bounce" to "ty = -Math.abs(Math.sin(time * 4)) * 90;\nscaleY = 0.92 + Math.abs(Math.cos(time * 4)) * 0.14;",
    "Wiggle" to "tx = wiggle(1.8, 65);\nty = wiggle(2.3, 30);",
    "Orbit" to "tx = Math.cos(time * 2.5) * 120;\nty = Math.sin(time * 2.5) * 55;"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpressionEditorSheet(
    layer: LayerData,
    draftCode: String,
    result: ScriptResult?,
    onDraftChange: (String) -> Unit,
    onApply: () -> Unit,
    onSimulateError: () -> Unit,
    onTestTimeout: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StudioPanel,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            // Header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Code,
                    contentDescription = null,
                    tint = StudioAmber,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.expression_editor_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioTextPrimary
                    )
                    Text(
                        text = "Layer: ${layer.name} · Vars: time, frame, fps, tx, ty, rotationDeg, scaleX, scaleY, opacity",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextMuted
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close editor",
                        tint = StudioTextSecondary
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Quick snippet chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                ExpressionSnippets.forEach { (label, snippet) ->
                    FilterChip(
                        selected = draftCode.trim() == snippet.trim(),
                        onClick = { onDraftChange(snippet) },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = StudioAmber.copy(alpha = 0.2f),
                            selectedLabelColor = StudioAmber,
                            labelColor = StudioTextSecondary
                        ),
                        modifier = Modifier.testTag("snippet_${label.lowercase()}")
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Monospace JS Code Editor Input
            OutlinedTextField(
                value = draftCode,
                onValueChange = onDraftChange,
                textStyle = CodeTextStyle.copy(color = StudioTextPrimary),
                placeholder = {
                    Text(
                        text = "tx = Math.sin(time * 4) * 80;\nrotationDeg = wiggle(2, 12);",
                        style = CodeTextStyle.copy(color = StudioTextMuted)
                    )
                },
                minLines = 4,
                maxLines = 8,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = StudioVoid,
                    unfocusedContainerColor = StudioVoid,
                    focusedBorderColor = StudioAmber,
                    unfocusedBorderColor = StudioOutline,
                    cursorColor = StudioAmber
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expression_code_input")
            )

            Spacer(Modifier.height(10.dp))

            // Live ScriptResult Status Banner (Ok / Error / Timeout)
            ScriptResultBanner(result = result ?: ScriptResult.Ok)

            Spacer(Modifier.height(12.dp))

            // Diagnostic simulation buttons for AI Studio verification + Primary Apply button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onSimulateError,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("simulate_error_button")
                ) {
                    Text(
                        text = stringResource(R.string.expression_test_error),
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioError
                    )
                }
                OutlinedButton(
                    onClick = onTestTimeout,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("simulate_timeout_button")
                ) {
                    Text(
                        text = stringResource(R.string.expression_test_timeout),
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioWarning
                    )
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = onApply,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioAmber,
                        contentColor = StudioOnAmber
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("apply_expression_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.expression_apply),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ScriptResultBanner(result: ScriptResult) {
    val (bg, fg, icon, title, detail) = when (result) {
        is ScriptResult.Ok -> Quintuple(
            StudioSuccessDim,
            StudioSuccess,
            Icons.Rounded.CheckCircle,
            "ScriptResult.Ok",
            "Compiled and evaluated cleanly into FloatArray transform buffer."
        )
        is ScriptResult.Error -> Quintuple(
            StudioErrorDim,
            StudioError,
            Icons.Rounded.ErrorOutline,
            "ScriptResult.Error${if (result.line > 0) " (line ${result.line})" else ""}",
            result.message
        )
        is ScriptResult.Timeout -> Quintuple(
            StudioWarningDim,
            StudioWarning,
            Icons.Rounded.TimerOff,
            "ScriptResult.Timeout (${result.timeoutMs} ms)",
            "Watchdog interrupted execution to prevent UI freeze (mirrors V8 TerminateExecution)."
        )
    }

    Surface(
        color = bg,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, fg.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
            .testTag("script_result_banner")
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier.padding(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier
                    .size(18.dp)
                    .padding(top = 1.dp)
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = fg
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextPrimary.copy(alpha = 0.9f)
                )
            }
        }
    }
}

private data class Quintuple<A, B, C, D, E>(
    val a: A, val b: B, val c: C, val d: D, val e: E
)
