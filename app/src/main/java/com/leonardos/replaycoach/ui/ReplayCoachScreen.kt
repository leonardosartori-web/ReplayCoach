package com.leonardos.replaycoach.ui

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface as MaterialSurface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.leonardos.replaycoach.R
import com.leonardos.replaycoach.core.PipelineStats
import com.leonardos.replaycoach.core.SessionState
import com.leonardos.replaycoach.ui.theme.ReplayCoachBrands
import com.leonardos.replaycoach.ui.theme.ReplayCoachTheme

data class ReplayScreenState(
    val sessionState: SessionState,
    val selectedDurationMs: Long,
    val recordingRemainingMs: Long,
    val savingClip: Boolean,
    val hasSavedClip: Boolean,
    val surfaceReady: Boolean,
    val stats: PipelineStats,
    val measuredFps: Long,
)

sealed interface ReplayDialogState {
    data object Privacy : ReplayDialogState
    data object ClipSaved : ReplayDialogState
    data class Error(val title: String, val message: String) : ReplayDialogState
}

@Composable
fun ReplayCoachScreen(
    state: ReplayScreenState,
    dialog: ReplayDialogState?,
    onStartStop: () -> Unit,
    onDurationSelected: (Long) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onShare: () -> Unit,
    onDismissDialog: () -> Unit,
    onConfirmPrivacy: () -> Unit,
    cameraOptions: List<CameraOption>,
    selectedCameraId: String?,
    audioEnabled: Boolean,
    onCameraSelected: (String?) -> Unit,
    onAudioClick: () -> Unit,
    videoContent: @Composable BoxScope.() -> Unit,
) {
    val brand = ReplayCoachTheme.brand
    val spacing = ReplayCoachTheme.spacing

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(brand.background),
    ) {
        val portrait = maxHeight > maxWidth
        videoContent()

        TopStatusBar(
            state = state,
            portrait = portrait,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding(),
        )

        if (state.sessionState == SessionState.PREVIEW
            || state.sessionState == SessionState.BUFFERING
            || state.sessionState == SessionState.IDLE
        ) {
            PreviewQuickControls(
                cameraOptions = cameraOptions,
                selectedCameraId = selectedCameraId,
                audioEnabled = audioEnabled,
                onCameraSelected = onCameraSelected,
                onAudioClick = onAudioClick,
                modifier = Modifier
                    .align(if (portrait) Alignment.TopEnd else Alignment.CenterStart)
                    .padding(
                        top = if (portrait) 96.dp else 0.dp,
                        start = if (portrait) 0.dp else spacing.lg,
                        end = spacing.lg,
                    ),
            )
            if (portrait) {
                DurationPanel(
                    selectedDurationMs = state.selectedDurationMs,
                    onDurationSelected = onDurationSelected,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = spacing.lg),
                )
            } else {
                DurationPanel(
                    selectedDurationMs = state.selectedDurationMs,
                    onDurationSelected = onDurationSelected,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = spacing.lg)
                        .width(260.dp),
                )
            }
        }

        BottomActions(
            state = state,
            onStartStop = onStartStop,
            onSave = onSave,
            onDiscard = onDiscard,
            compact = maxWidth < 760.dp,
            portrait = portrait,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        )
    }

    when (dialog) {
        ReplayDialogState.Privacy -> PrivacyDialog(onConfirmPrivacy)
        ReplayDialogState.ClipSaved -> ClipSavedDialog(onDismissDialog, onShare)
        is ReplayDialogState.Error -> MessageDialog(
            title = dialog.title,
            message = dialog.message,
            onDismiss = onDismissDialog,
        )
        null -> Unit
    }
}

@Composable
private fun PreviewQuickControls(
    cameraOptions: List<CameraOption>,
    selectedCameraId: String?,
    audioEnabled: Boolean,
    onCameraSelected: (String?) -> Unit,
    onAudioClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var cameraMenuOpen by remember { mutableStateOf(false) }
    val cameraLabel = cameraOptions.firstOrNull { it.id == selectedCameraId }?.label
        ?.substringBefore(" · ") ?: "Automatica"
    Column(modifier, horizontalAlignment = Alignment.End) {
        OutlinedButton(onClick = { cameraMenuOpen = true }) {
            Text("Camera: $cameraLabel", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = cameraMenuOpen, onDismissRequest = { cameraMenuOpen = false }) {
            DropdownMenuItem(
                text = { Text("Automatica") },
                onClick = { onCameraSelected(null); cameraMenuOpen = false },
            )
            cameraOptions.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = { onCameraSelected(option.id); cameraMenuOpen = false },
                )
            }
        }
        TextButton(onClick = onAudioClick) {
            Text(if (audioEnabled) "Audio attivo" else "Audio disattivato")
        }
    }
}

@Composable
fun ReplayCameraSurface(
    keepScreenOn: Boolean,
    onSurfaceReady: (Surface) -> Unit,
    onSurfaceDestroyed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.delayed_preview)
    AndroidView(
        modifier = modifier.semantics { contentDescription = description },
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        onSurfaceReady(holder.surface)
                    }

                    override fun surfaceChanged(
                        holder: SurfaceHolder,
                        format: Int,
                        width: Int,
                        height: Int,
                    ) {
                        onSurfaceReady(holder.surface)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        onSurfaceDestroyed()
                    }
                })
            }
        },
        update = { view -> view.keepScreenOn = keepScreenOn },
    )
}

@Composable
private fun TopStatusBar(
    state: ReplayScreenState,
    portrait: Boolean,
    modifier: Modifier = Modifier,
) {
    val brand = ReplayCoachTheme.brand
    val spacing = ReplayCoachTheme.spacing
    val (status, statusColor) = statusPresentation(state)
    val stats = if (state.stats.width == 0) {
        stringResource(R.string.stats_initial)
    } else {
        stringResource(
            R.string.stats_format,
            state.stats.width,
            state.stats.height,
            state.stats.targetFps,
            state.measuredFps,
            state.stats.bufferedBytes / (1024.0 * 1024.0),
            state.stats.effectiveDelayMs,
            state.stats.droppedFrames,
        )
    }
    if (portrait) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(brand.surface.copy(alpha = 0.85f))
                .padding(horizontal = spacing.lg, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_logo),
                    contentDescription = null,
                    tint = brand.accent,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(spacing.sm))
                Text(
                    text = stringResource(R.string.brand_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = brand.text,
                )
                Spacer(Modifier.width(spacing.md))
                StatusDot(
                    isReplaying = state.sessionState == SessionState.RECORDING
                        || state.sessionState == SessionState.REPLAYING
                        || state.sessionState == SessionState.REVIEW_READY,
                    color = statusColor,
                )
                Spacer(Modifier.width(spacing.sm))
                Text(
                    text = status,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColor,
                )
            }
            Text(
                text = stats,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = brand.mutedText,
            )
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(brand.surface.copy(alpha = 0.85f))
                .padding(horizontal = spacing.xl, vertical = spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_logo),
                contentDescription = null,
                tint = brand.accent,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(spacing.sm))
            Text(
                text = stringResource(R.string.brand_name),
                style = MaterialTheme.typography.titleMedium,
                color = brand.text,
            )
            Spacer(Modifier.width(spacing.xl))
            StatusDot(
                isReplaying = state.sessionState == SessionState.RECORDING
                    || state.sessionState == SessionState.REPLAYING
                    || state.sessionState == SessionState.REVIEW_READY,
                color = statusColor,
            )
            Spacer(Modifier.width(spacing.sm))
            Text(
                text = status,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = statusColor,
            )
            Text(
                text = stats,
                style = MaterialTheme.typography.bodyMedium,
                color = brand.mutedText,
            )
        }
    }
}

@Composable
private fun StatusDot(isReplaying: Boolean, color: Color) {
    if (isReplaying) {
        val transition = rememberInfiniteTransition(label = "pulse")
        val alpha by transition.animateFloat(
            initialValue = 0.3f,
            targetValue = 0.8f,
            animationSpec = infiniteRepeatable(
                animation = tween(800),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulseAlpha"
        )
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(16.dp)) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(color.copy(alpha = alpha)))
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        }
    } else {
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        }
    }
}

@Composable
private fun statusPresentation(screen: ReplayScreenState): Pair<String, Color> {
    val brand = ReplayCoachTheme.brand
    val state = screen.sessionState
    val remainingSeconds = (screen.recordingRemainingMs + 999L) / 1_000L
    return when {
        state == SessionState.ERROR -> stringResource(R.string.status_error) to brand.danger
        state == SessionState.STOPPING -> stringResource(R.string.status_stopping) to brand.mutedText
        state == SessionState.STARTING -> stringResource(R.string.status_starting) to brand.warning
        state == SessionState.RECORDING -> stringResource(R.string.status_recording, remainingSeconds) to brand.warning
        state == SessionState.REPLAYING -> stringResource(R.string.status_replaying) to brand.success
        state == SessionState.REVIEW_READY -> stringResource(R.string.status_review_ready) to brand.success
        state == SessionState.BUFFERING -> stringResource(R.string.status_buffering) to brand.warning
        state == SessionState.PREVIEW -> stringResource(R.string.status_preview) to brand.mutedText
        else -> stringResource(R.string.idle) to brand.success
    }
}

@Composable
private fun DurationPanel(
    selectedDurationMs: Long,
    onDurationSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val brand = ReplayCoachTheme.brand
    val spacing = ReplayCoachTheme.spacing
    MaterialSurface(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = brand.surface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, brand.outline.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.replay_duration_label),
                style = MaterialTheme.typography.labelSmall,
                color = brand.mutedText,
            )
            Text(
                text = stringResource(R.string.replay_duration_unit, selectedDurationMs / 1_000),
                modifier = Modifier.padding(vertical = spacing.xs),
                style = MaterialTheme.typography.displaySmall,
                color = brand.text,
            )
            Text(
                text = stringResource(R.string.replay_duration_hint),
                style = MaterialTheme.typography.bodySmall,
                color = brand.mutedText,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(spacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                listOf(10L, 20L, 30L, 60L).forEach { seconds ->
                    DurationChoice(
                        seconds = seconds,
                        selected = selectedDurationMs == seconds * 1_000,
                        onClick = { onDurationSelected(seconds * 1_000) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DurationChoice(seconds: Long, selected: Boolean, onClick: () -> Unit) {
    val brand = ReplayCoachTheme.brand
    val background = if (selected) brand.accent.copy(alpha = 0.15f) else Color.Transparent
    val foreground = if (selected) brand.accent else brand.text
    val border = if (selected) BorderStroke(1.5.dp, brand.accent) else BorderStroke(1.dp, brand.outline.copy(alpha = 0.5f))
    Button(
        onClick = onClick,
        modifier = Modifier.size(width = 52.dp, height = 44.dp),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            containerColor = background,
            contentColor = foreground,
        ),
        border = border,
        contentPadding = PaddingValues(0.dp),
    ) {
        Text(text = seconds.toString(), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BottomActions(
    state: ReplayScreenState,
    onStartStop: () -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    compact: Boolean,
    portrait: Boolean,
    modifier: Modifier = Modifier,
) {
    val brand = ReplayCoachTheme.brand
    val spacing = ReplayCoachTheme.spacing
    val isRecording = state.sessionState == SessionState.RECORDING
    val isReplaying = state.sessionState == SessionState.REPLAYING
    val isReviewReady = state.sessionState == SessionState.REVIEW_READY
    val remainingSeconds = (state.recordingRemainingMs + 999L) / 1_000L

    val startLabel = when {
        isReviewReady -> stringResource(R.string.replay_loop)
        isReplaying -> stringResource(R.string.status_replaying)
        isRecording -> stringResource(R.string.stop_early, remainingSeconds)
        else -> stringResource(R.string.start_replay, state.selectedDurationMs / 1_000)
    }
    val primaryEnabled = state.surfaceReady && (
        state.sessionState == SessionState.PREVIEW
            || state.sessionState == SessionState.RECORDING
            || state.sessionState == SessionState.IDLE
            || state.sessionState == SessionState.ERROR
        )

    if (portrait) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(brand.surface.copy(alpha = 0.85f))
                .padding(horizontal = spacing.lg, vertical = spacing.md),
            verticalArrangement = Arrangement.spacedBy(spacing.sm),
        ) {
            Button(
                onClick = onStartStop,
                enabled = primaryEnabled,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) brand.warning else brand.accent,
                    contentColor = if (isRecording) Color.White else brand.onAccent,
                    disabledContainerColor = brand.surface,
                    disabledContentColor = brand.mutedText,
                ),
            ) {
                Text(startLabel, style = MaterialTheme.typography.labelLarge)
            }
            if (isReviewReady) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    Button(
                        onClick = onSave,
                        enabled = !state.savingClip,
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = brand.accent,
                            contentColor = brand.onAccent,
                            disabledContainerColor = brand.elevatedSurface,
                            disabledContentColor = brand.mutedText,
                        ),
                        contentPadding = PaddingValues(horizontal = spacing.sm),
                    ) {
                        Text(
                            stringResource(if (state.savingClip) R.string.saving_clip else R.string.save_clip),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onDiscard,
                        enabled = !state.savingClip,
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = brand.danger.copy(alpha = 0.08f),
                            contentColor = brand.danger,
                            disabledContentColor = brand.mutedText,
                        ),
                        border = BorderStroke(1.5.dp, brand.danger),
                        contentPadding = PaddingValues(horizontal = spacing.sm),
                    ) {
                        Text(stringResource(R.string.discard_replay), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    } else {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .background(brand.surface.copy(alpha = 0.85f))
                .padding(horizontal = spacing.xl, vertical = spacing.md),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onStartStop,
                enabled = primaryEnabled,
                modifier = Modifier.width(if (compact) 200.dp else 230.dp).height(54.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) brand.warning else brand.accent,
                    contentColor = if (isRecording) Color.White else brand.onAccent,
                    disabledContainerColor = brand.surface,
                    disabledContentColor = brand.mutedText,
                ),
            ) {
                Text(startLabel, style = MaterialTheme.typography.labelLarge)
            }
            if (isReviewReady) {
                Spacer(Modifier.width(spacing.md))
                Button(
                    onClick = onSave,
                    enabled = !state.savingClip,
                    modifier = Modifier.width(if (compact) 160.dp else 190.dp).height(54.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = brand.accent,
                        contentColor = brand.onAccent,
                        disabledContainerColor = brand.elevatedSurface,
                        disabledContentColor = brand.mutedText,
                    ),
                ) {
                    Text(stringResource(if (state.savingClip) R.string.saving_clip else R.string.save_clip))
                }
                Spacer(Modifier.width(spacing.md))
                OutlinedButton(
                    onClick = onDiscard,
                    enabled = !state.savingClip,
                    modifier = Modifier.width(if (compact) 150.dp else 180.dp).height(54.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = brand.danger.copy(alpha = 0.08f),
                        contentColor = brand.danger,
                        disabledContentColor = brand.mutedText,
                    ),
                    border = BorderStroke(1.5.dp, brand.danger),
                ) {
                    Text(stringResource(R.string.discard_replay))
                }
            }
        }
    }
}

@Composable
private fun PrivacyDialog(onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.privacy_title)) },
        text = { Text(stringResource(R.string.privacy_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.understood))
            }
        },
    )
}

@Composable
private fun ClipSavedDialog(onDismiss: () -> Unit, onShare: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.clip_saved_title)) },
        text = { Text(stringResource(R.string.clip_saved_message)) },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
        confirmButton = {
            TextButton(onClick = onShare) { Text(stringResource(R.string.share)) }
        },
    )
}

@Composable
private fun MessageDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) }
        },
    )
}

@Preview(widthDp = 960, heightDp = 440, showBackground = true)
@Composable
private fun ReplayCoachPreview() {
    ReplayCoachTheme {
        ReplayCoachScreen(
            state = ReplayScreenState(
                sessionState = SessionState.REPLAYING,
                selectedDurationMs = 20_000,
                recordingRemainingMs = 0,
                savingClip = false,
                hasSavedClip = true,
                surfaceReady = true,
                stats = PipelineStats(320, 280, 2, 4_200_000, 5_040, 1280, 720, 30),
                measuredFps = 30,
            ),
            dialog = null,
            onStartStop = {},
            onDurationSelected = {},
            onSave = {},
            onDiscard = {},
            onShare = {},
            onDismissDialog = {},
            onConfirmPrivacy = {},
            cameraOptions = listOf(CameraOption("0", "Posteriore · 0")),
            selectedCameraId = "0",
            audioEnabled = false,
            onCameraSelected = {},
            onAudioClick = {},
            videoContent = {
                Box(Modifier.fillMaxSize().background(Color(0xFF263744)))
            },
        )
    }
}
