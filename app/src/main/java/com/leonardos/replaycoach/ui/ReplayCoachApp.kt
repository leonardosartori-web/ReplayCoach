package com.leonardos.replaycoach.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Size
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.leonardos.replaycoach.R
import com.leonardos.replaycoach.library.ReplayClip
import com.leonardos.replaycoach.ui.theme.ReplayCoachBrand
import com.leonardos.replaycoach.ui.theme.ReplayCoachTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

sealed interface AppDestination {
    data object Home : AppDestination
    data object Library : AppDestination
    data object Settings : AppDestination
    data object Live : AppDestination
    data class Player(val clip: ReplayClip) : AppDestination
}

data class UiNotification(
    val id: Long,
    val message: String,
    val actionLabel: String? = null,
)

data class CameraOption(val id: String?, val label: String)

@Composable
fun ReplayCoachApp(
    destination: AppDestination,
    clips: List<ReplayClip>,
    clipsLoading: Boolean,
    notification: UiNotification?,
    onNavigate: (AppDestination) -> Unit,
    onRefreshClips: () -> Unit,
    onShareClip: (ReplayClip) -> Unit,
    onRenameClip: (ReplayClip, String) -> Unit,
    onDeleteClip: (ReplayClip) -> Unit,
    onNotificationConsumed: () -> Unit,
    onNotificationAction: () -> Unit,
    cameraOptions: List<CameraOption>,
    selectedCameraId: String?,
    audioEnabled: Boolean,
    onCameraSelected: (String?) -> Unit,
    onAudioEnabledChanged: (Boolean) -> Unit,
    liveContent: @Composable () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    LaunchedEffect(notification?.id) {
        val current = notification ?: return@LaunchedEffect
        val result = snackbarHostState.showSnackbar(
            message = current.message,
            actionLabel = current.actionLabel,
            withDismissAction = true,
        )
        onNotificationConsumed()
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
            onNotificationAction()
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (destination) {
            AppDestination.Home -> HomeScreen(
                clips = clips,
                loading = clipsLoading,
                onStart = { onNavigate(AppDestination.Live) },
                onOpenLibrary = { onNavigate(AppDestination.Library) },
                onOpenClip = { onNavigate(AppDestination.Player(it)) },
                onRefresh = onRefreshClips,
                onNavigate = onNavigate,
            )
            AppDestination.Library -> LibraryScreen(
                clips = clips,
                loading = clipsLoading,
                onOpenClip = { onNavigate(AppDestination.Player(it)) },
                onRefresh = onRefreshClips,
                onNavigate = onNavigate,
            )
            AppDestination.Settings -> SettingsScreen(
                onNavigate = onNavigate,
                cameraOptions = cameraOptions,
                selectedCameraId = selectedCameraId,
                audioEnabled = audioEnabled,
                onCameraSelected = onCameraSelected,
                onAudioEnabledChanged = onAudioEnabledChanged,
            )
            AppDestination.Live -> {
                BackHandler { onNavigate(AppDestination.Home) }
                liveContent()
            }
            is AppDestination.Player -> PlayerScreen(
                clip = destination.clip,
                onBack = { onNavigate(AppDestination.Library) },
                onShare = { onShareClip(destination.clip) },
                onRename = { onRenameClip(destination.clip, it) },
                onDelete = { onDeleteClip(destination.clip) },
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = when {
                        destination == AppDestination.Live && portrait -> 138.dp
                        destination == AppDestination.Live -> 86.dp
                        else -> 12.dp
                    },
                ),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(
    clips: List<ReplayClip>,
    loading: Boolean,
    onStart: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenClip: (ReplayClip) -> Unit,
    onRefresh: () -> Unit,
    onNavigate: (AppDestination) -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }
    AppScaffold(AppDestination.Home, onNavigate, title = stringResource(R.string.home)) { padding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val portrait = maxHeight > maxWidth
            val compactLandscape = !portrait && maxHeight < 420.dp
            if (portrait) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(ReplayCoachTheme.spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(ReplayCoachTheme.spacing.lg),
                ) {
                    item {
                        HomeHeroCard(
                            onStart = onStart,
                            compact = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    item {
                        RecentHeader(onOpenLibrary)
                    }
                    if (clips.isEmpty()) {
                        item {
                            EmptyLibrary(
                                loading = loading,
                                modifier = Modifier.fillMaxWidth().height(150.dp),
                            )
                        }
                    } else {
                        items(clips.take(4), key = { it.uri.toString() }) { clip ->
                            ReplayClipRow(clip, onOpenClip)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(ReplayCoachTheme.spacing.xl),
                    horizontalArrangement = Arrangement.spacedBy(ReplayCoachTheme.spacing.xl),
                ) {
                    HomeHeroCard(
                        onStart = onStart,
                        compact = compactLandscape,
                        modifier = Modifier.fillMaxHeight().weight(0.42f),
                    )
                    Column(modifier = Modifier.weight(0.58f)) {
                        RecentHeader(onOpenLibrary)
                        if (clips.isEmpty()) {
                            EmptyLibrary(loading, Modifier.fillMaxSize())
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(clips.take(4), key = { it.uri.toString() }) { clip ->
                                    ReplayClipRow(clip, onOpenClip)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeroCard(
    onStart: () -> Unit,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val startLabel = stringResource(R.string.start_session)
    val brand = ReplayCoachTheme.brand
    val spacing = ReplayCoachTheme.spacing
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = brand.elevatedSurface.copy(alpha = 0.4f)),
        border = androidx.compose.foundation.BorderStroke(1.dp, brand.outline),
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (compact) spacing.lg else spacing.xxl),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    text = stringResource(R.string.home_headline),
                    maxLines = if (compact) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    style = if (compact) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.displaySmall,
                    color = brand.text,
                )
                Spacer(Modifier.height(if (compact) spacing.sm else spacing.md))
                Text(
                    text = stringResource(R.string.home_explanation),
                    maxLines = if (compact) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    color = brand.mutedText,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!compact) {
                    Spacer(Modifier.height(spacing.lg))
                    listOf(
                        1 to R.string.home_step_choose,
                        2 to R.string.home_step_perform,
                        3 to R.string.home_step_watch,
                    ).forEach { (num, stepRes) ->
                        HomeStepChip(
                            number = num,
                            text = stringResource(stepRes),
                            brand = brand,
                        )
                    }
                }
                Spacer(Modifier.height(if (compact) spacing.sm else spacing.lg))
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 360.dp)
                        .height(if (compact) 48.dp else 56.dp)
                        .semantics { contentDescription = startLabel },
                    shape = MaterialTheme.shapes.medium, // Sharp corners
                    colors = ButtonDefaults.buttonColors(
                        containerColor = brand.accent,
                        contentColor = brand.onAccent,
                    ),
                ) {
                    Text(startLabel, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun HomeStepChip(number: Int, text: String, brand: ReplayCoachBrand) {
    Row(
        modifier = Modifier.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(brand.accentSubtle, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = brand.accent,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = brand.text,
        )
    }
}

@Composable
private fun RecentHeader(onOpenLibrary: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = stringResource(R.string.recent_replays),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleLarge,
        )
        TextButton(onClick = onOpenLibrary) { Text(stringResource(R.string.show_all)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryScreen(
    clips: List<ReplayClip>,
    loading: Boolean,
    onOpenClip: (ReplayClip) -> Unit,
    onRefresh: () -> Unit,
    onNavigate: (AppDestination) -> Unit,
) {
    LaunchedEffect(Unit) { onRefresh() }
    AppScaffold(AppDestination.Library, onNavigate, stringResource(R.string.replay_library)) { padding ->
        if (clips.isEmpty()) {
            EmptyLibrary(loading, Modifier.fillMaxSize().padding(padding))
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(ReplayCoachTheme.spacing.xl),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(clips, key = { it.uri.toString() }) { clip ->
                    ReplayClipRow(clip, onOpenClip)
                }
            }
        }
    }
}

@Composable
private fun ReplayClipRow(clip: ReplayClip, onOpen: (ReplayClip) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onOpen(clip) },
        colors = CardDefaults.cardColors(containerColor = ReplayCoachTheme.brand.elevatedSurface),
    ) {
        BoxWithConstraints {
            val compact = maxWidth < 480.dp
            val thumbnailWidth = if (compact) 108.dp else 150.dp
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ClipThumbnail(clip, Modifier.width(thumbnailWidth).aspectRatio(16f / 9f))
                Spacer(Modifier.width(if (compact) 10.dp else 16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = clip.displayName.removeSuffix(".mp4"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = formatClipDetails(clip),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = ReplayCoachTheme.brand.mutedText,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text("▶", color = ReplayCoachTheme.brand.accent, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
private fun ClipThumbnail(clip: ReplayClip, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, clip.uri) {
        value = withContext(Dispatchers.IO) { loadThumbnail(context, clip) }
    }
    Box(
        modifier = modifier
            .background(Color.Black, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } ?: Text("▶", color = ReplayCoachTheme.brand.accent)
    }
}

private fun loadThumbnail(context: Context, clip: ReplayClip): Bitmap? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        context.contentResolver.loadThumbnail(clip.uri, Size(320, 180), null)
    } else {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, clip.uri)
            retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally {
            retriever.release()
        }
    }
} catch (_: Exception) {
    null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(
    onNavigate: (AppDestination) -> Unit,
    cameraOptions: List<CameraOption>,
    selectedCameraId: String?,
    audioEnabled: Boolean,
    onCameraSelected: (String?) -> Unit,
    onAudioEnabledChanged: (Boolean) -> Unit,
) {
    AppScaffold(AppDestination.Settings, onNavigate, stringResource(R.string.settings)) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val portrait = maxHeight > maxWidth
            if (portrait) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(ReplayCoachTheme.spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(ReplayCoachTheme.spacing.lg),
                ) {
                    item {
                        CaptureSettings(
                            cameraOptions, selectedCameraId, audioEnabled,
                            onCameraSelected, onAudioEnabledChanged,
                        )
                    }
                    item {
                        SettingGroup("Privacy e Sicurezza", Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(R.string.privacy_message),
                                style = MaterialTheme.typography.bodyMedium,
                                color = ReplayCoachTheme.brand.mutedText,
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxSize().padding(ReplayCoachTheme.spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(ReplayCoachTheme.spacing.lg),
                ) {
                    CaptureSettings(
                        cameraOptions, selectedCameraId, audioEnabled,
                        onCameraSelected, onAudioEnabledChanged,
                    )
                    SettingGroup("Privacy e Sicurezza", Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.privacy_message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ReplayCoachTheme.brand.mutedText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CaptureSettings(
    cameraOptions: List<CameraOption>,
    selectedCameraId: String?,
    audioEnabled: Boolean,
    onCameraSelected: (String?) -> Unit,
    onAudioEnabledChanged: (Boolean) -> Unit,
) {
    SettingGroup("Acquisizione", Modifier.fillMaxWidth()) {
        Text("Fotocamera", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        cameraOptions.forEach { option ->
            ChoiceButton(
                label = option.label,
                selected = option.id == selectedCameraId,
                onClick = { onCameraSelected(option.id) },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Registra audio", style = MaterialTheme.typography.titleMedium)
                Text("Usa il microfono durante la registrazione.", color = ReplayCoachTheme.brand.mutedText)
            }
            Switch(checked = audioEnabled, onCheckedChange = onAudioEnabledChanged)
        }
    }
}

@Composable
private fun SettingGroup(title: String, modifier: Modifier, content: @Composable () -> Unit) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = ReplayCoachTheme.brand.elevatedSurface)) {
        Column(Modifier.fillMaxWidth().padding(24.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(18.dp))
            content()
        }
    }
}

@Composable
private fun ChoiceButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selected) Button(onClick = onClick, modifier = modifier) { Text(label, maxLines = 1) }
    else OutlinedButton(onClick = onClick, modifier = modifier) { Text(label, maxLines = 1) }
}

@Composable
private fun PlayerScreen(
    clip: ReplayClip,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalView.current.findViewTreeLifecycleOwner()
    val player = remember(clip.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(clip.uri))
            prepare()
            playWhenReady = true
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    DisposableEffect(player, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }
    var speed by remember { mutableFloatStateOf(1f) }
    var renameVisible by remember { mutableStateOf(false) }
    var deleteVisible by remember { mutableStateOf(false) }
    var focusMode by rememberSaveable { mutableStateOf(false) }

    BackHandler {
        if (focusMode) focusMode = false else onBack()
    }

    if (focusMode) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .safeDrawingPadding(),
        ) {
            ReplayVideoSurface(
                player = player,
                focusMode = true,
                onToggleFocusMode = { focusMode = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(ReplayCoachTheme.brand.background)
                .safeDrawingPadding(),
        ) {
            val portrait = maxHeight > maxWidth
            val compactLandscape = !portrait && maxHeight < 600.dp
            val analysisWidth = (maxWidth * 0.25f).coerceIn(210.dp, 300.dp)
            Column(Modifier.fillMaxSize()) {
                PlayerHeader(
                    clipName = clip.displayName.removeSuffix(".mp4"),
                    portrait = portrait,
                    compact = compactLandscape,
                    onBack = onBack,
                    onRename = { renameVisible = true },
                    onShare = onShare,
                    onDelete = { deleteVisible = true },
                )
                if (portrait) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ReplayVideoSurface(
                            player = player,
                            focusMode = false,
                            onToggleFocusMode = { focusMode = true },
                            modifier = Modifier.fillMaxWidth().weight(1f),
                        )
                        AnalysisPanel(
                            player = player,
                            speed = speed,
                            portrait = true,
                            compact = false,
                            scrollable = true,
                            onSpeedSelected = {
                                speed = it
                                player.setPlaybackSpeed(it)
                            },
                            modifier = Modifier.fillMaxWidth().weight(0.5f),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ReplayVideoSurface(
                            player = player,
                            focusMode = false,
                            onToggleFocusMode = { focusMode = true },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        AnalysisPanel(
                            player = player,
                            speed = speed,
                            portrait = false,
                            compact = compactLandscape,
                            scrollable = true,
                            onSpeedSelected = {
                                speed = it
                                player.setPlaybackSpeed(it)
                            },
                            modifier = Modifier.width(analysisWidth).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }

    if (renameVisible) {
        RenameDialog(
            initialName = clip.displayName.removeSuffix(".mp4"),
            onDismiss = { renameVisible = false },
            onConfirm = {
                renameVisible = false
                onRename(it)
            },
        )
    }
    if (deleteVisible) {
        AlertDialog(
            onDismissRequest = { deleteVisible = false },
            title = { Text(stringResource(R.string.delete_replay_title)) },
            text = { Text(stringResource(R.string.delete_replay_message)) },
            dismissButton = {
                TextButton(onClick = { deleteVisible = false }) { Text(stringResource(R.string.cancel)) }
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteVisible = false
                    onDelete()
                }) { Text(stringResource(R.string.delete), color = ReplayCoachTheme.brand.danger) }
            },
        )
    }
}

@Composable
private fun ReplayVideoSurface(
    player: ExoPlayer,
    focusMode: Boolean,
    onToggleFocusMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.background(Color.Black, RoundedCornerShape(12.dp))) {
        ReplayPlayerView(player, Modifier.fillMaxSize())
        TextButton(
            onClick = onToggleFocusMode,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .background(Color.Black.copy(alpha = 0.68f), RoundedCornerShape(10.dp)),
            colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
        ) {
            Text(
                stringResource(if (focusMode) R.string.reduce_video else R.string.expand_video),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PlayerHeader(
    clipName: String,
    portrait: Boolean,
    compact: Boolean,
    onBack: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    if (portrait) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
                Text(
                    clipName,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    color = ReplayCoachTheme.brand.text,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(
                    onClick = onRename,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) { Text(stringResource(R.string.rename), maxLines = 1) }
                TextButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) { Text(stringResource(R.string.share_short), maxLines = 1) }
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    Text(
                        stringResource(R.string.delete),
                        maxLines = 1,
                        color = ReplayCoachTheme.brand.danger,
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 60.dp else 72.dp)
                .padding(horizontal = if (compact) 10.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text(stringResource(R.string.back)) }
            Text(
                clipName,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = if (compact) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.titleLarge
                },
                color = ReplayCoachTheme.brand.text,
            )
            TextButton(onClick = onRename) { Text(stringResource(R.string.rename)) }
            TextButton(onClick = onShare) { Text(stringResource(R.string.share_short)) }
            TextButton(onClick = onDelete) {
                Text(stringResource(R.string.delete), color = ReplayCoachTheme.brand.danger)
            }
        }
    }
}

@Composable
private fun ReplayPlayerView(player: ExoPlayer, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { viewContext ->
            PlayerView(viewContext).apply {
                this.player = player
                useController = true
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
            }
        },
        update = { it.player = player },
        modifier = modifier,
    )
}

@Composable
private fun AnalysisPanel(
    player: ExoPlayer,
    speed: Float,
    portrait: Boolean,
    compact: Boolean,
    scrollable: Boolean,
    onSpeedSelected: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = ReplayCoachTheme.brand.elevatedSurface),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (scrollable) Modifier.verticalScroll(rememberScrollState())
                    else Modifier,
                )
                .padding(
                when {
                    compact -> 12.dp
                    portrait -> 14.dp
                    else -> 18.dp
                },
            ),
            verticalArrangement = Arrangement.spacedBy(
                when {
                    compact -> 6.dp
                    portrait -> 8.dp
                    else -> 12.dp
                },
            ),
        ) {
            Text(stringResource(R.string.analysis), style = MaterialTheme.typography.titleLarge)
            if (!compact) {
                Text(stringResource(R.string.playback_speed), color = ReplayCoachTheme.brand.mutedText)
            }
            if (portrait || compact) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(0.25f, 0.5f, 1f).forEach { value ->
                        ChoiceButton(
                            label = compactSpeedLabel(value),
                            selected = speed == value,
                            onClick = { onSpeedSelected(value) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                listOf(0.25f, 0.5f, 1f).forEach { value ->
                    ChoiceButton(
                        label = "${value}×",
                        selected = speed == value,
                        onClick = { onSpeedSelected(value) },
                    )
                }
            }
            HorizontalDivider()
            if (portrait) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FrameButton(previous = true, player = player, modifier = Modifier.weight(1f))
                    FrameButton(previous = false, player = player, modifier = Modifier.weight(1f))
                }
            } else {
                FrameButton(previous = true, player = player, modifier = Modifier.fillMaxWidth())
                FrameButton(previous = false, player = player, modifier = Modifier.fillMaxWidth())
            }
            if (!compact) {
                Text(
                    stringResource(R.string.loop_enabled),
                    color = ReplayCoachTheme.brand.success,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

private fun compactSpeedLabel(speed: Float): String = when (speed) {
    0.25f -> "¼×"
    0.5f -> "½×"
    else -> "1×"
}

@Composable
private fun FrameButton(previous: Boolean, player: ExoPlayer, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = {
            player.pause()
            val target = if (previous) {
                (player.currentPosition - 33L).coerceAtLeast(0L)
            } else {
                player.currentPosition + 33L
            }
            player.seekTo(target)
        },
        modifier = modifier,
    ) {
        Text(
            stringResource(if (previous) R.string.previous_frame else R.string.next_frame),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RenameDialog(initialName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_replay)) },
        text = { TextField(value = name, onValueChange = { name = it }, singleLine = true) },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text(stringResource(R.string.save))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppScaffold(
    selected: AppDestination,
    onNavigate: (AppDestination) -> Unit,
    title: String,
    content: @Composable (PaddingValues) -> Unit,
) {
    val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    val brand = ReplayCoachTheme.brand
    val destinations = listOf(
        AppDestination.Home to stringResource(R.string.home),
        AppDestination.Library to stringResource(R.string.replays),
        AppDestination.Settings to stringResource(R.string.settings),
    )
    if (portrait) {
        Scaffold(
            containerColor = brand.background,
            topBar = { TopAppBar(title = { Text(title) }) },
            bottomBar = {
                NavigationBar(containerColor = brand.surface) {
                    destinations.forEach { (destination, label) ->
                        val iconRes = when (destination) {
                            AppDestination.Home -> R.drawable.ic_nav_home
                            AppDestination.Library -> R.drawable.ic_nav_library
                            else -> R.drawable.ic_nav_settings
                        }
                        NavigationBarItem(
                            selected = selected == destination,
                            onClick = { onNavigate(destination) },
                            icon = {
                                Icon(
                                    painter = painterResource(id = iconRes),
                                    contentDescription = label,
                                )
                            },
                            label = { Text(label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = brand.accent,
                                unselectedIconColor = brand.mutedText,
                                indicatorColor = brand.accentSubtle,
                                selectedTextColor = brand.accent,
                                unselectedTextColor = brand.mutedText,
                            ),
                        )
                    }
                }
            },
            content = content,
        )
    } else {
        Row(Modifier.fillMaxSize().background(brand.background)) {
            NavigationRail(containerColor = brand.surface) {
                Spacer(Modifier.weight(1f))
                destinations.forEach { (destination, label) ->
                    val iconRes = when (destination) {
                        AppDestination.Home -> R.drawable.ic_nav_home
                        AppDestination.Library -> R.drawable.ic_nav_library
                        else -> R.drawable.ic_nav_settings
                    }
                    NavigationRailItem(
                        selected = selected == destination,
                        onClick = { onNavigate(destination) },
                        icon = {
                            Icon(
                                painter = painterResource(id = iconRes),
                                contentDescription = label,
                            )
                        },
                        label = { Text(label, maxLines = 1) },
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = brand.accent,
                            unselectedIconColor = brand.mutedText,
                            indicatorColor = brand.accentSubtle,
                            selectedTextColor = brand.accent,
                            unselectedTextColor = brand.mutedText,
                        ),
                    )
                }
                Spacer(Modifier.weight(1f))
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = brand.background,
                topBar = { TopAppBar(title = { Text(title) }) },
                content = content,
            )
        }
    }
}

@Composable
private fun EmptyLibrary(loading: Boolean, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (loading) stringResource(R.string.loading_replays)
                else stringResource(R.string.no_replays),
                style = MaterialTheme.typography.titleLarge,
            )
            if (!loading) Text(
                stringResource(R.string.no_replays_explanation),
                color = ReplayCoachTheme.brand.mutedText,
            )
        }
    }
}

private fun formatClipDetails(clip: ReplayClip): String {
    val seconds = (clip.durationMs / 1_000L).coerceAtLeast(0)
    val sizeMb = clip.sizeBytes / (1024.0 * 1024.0)
    val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault())
        .format(Date(clip.createdAtMs))
    val resolution = if (clip.width > 0 && clip.height > 0) " · ${clip.width}×${clip.height}" else ""
    return "$date · ${seconds}s$resolution · ${String.format(Locale.getDefault(), "%.1f MB", sizeMb)}"
}
