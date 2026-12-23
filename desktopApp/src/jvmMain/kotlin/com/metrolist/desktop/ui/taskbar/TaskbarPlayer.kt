package com.metrolist.desktop.ui.taskbar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.metrolist.desktop.generated.resources.taskbar_player_open
import com.metrolist.desktop.state.playback.ListenTogetherState
import com.metrolist.desktop.state.playback.PlayerState
import com.metrolist.desktop.ui.components.AsyncImage
import com.metrolist.desktop.ui.theme.MetrolistTheme
import com.metrolist.desktop.utils.ComposeTrayManager
import com.metrolist.desktop.window.PlayerDock
import com.metrolist.desktop.window.TaskbarPlayerLayout
import com.metrolist.desktop.window.WindowVisibility
import com.metrolist.desktop.window.WindowsTaskbarButton
import com.metrolist.desktop.window.WindowsTaskbarPlacement
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.previous
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.utils.OsUtil
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.WinDef.HWND
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import java.awt.Point
import java.awt.Rectangle
import kotlin.math.abs
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import com.metrolist.desktop.generated.resources.Res as VibeBoxRes

/**
 * The small player that takes over while VibeBox is minimized. It stands on the taskbar and can be dragged
 * to another edge of the screen or to the desktop, where it grows. Windows 11 lets nobody into the taskbar itself, so this is a window over it.
 */
@Composable
fun TaskbarPlayerWindow(programMinimized: Boolean) {
    if (!OsUtil.isWindows || !programMinimized || !Settings.shared.taskbarPlayerEnabled) return
    if (PlayerState.showMiniplayer || PlayerState.currentTrack == null) return

    // Explorer starting anew takes the window of the player along, then the player gets another one.
    var attempt by remember { mutableIntStateOf(0) }
    key(attempt) { TaskbarPlayerWindow(onLost = { attempt++ }) }
}

@Composable
private fun TaskbarPlayerWindow(onLost: () -> Unit) {
    val placement = remember { TaskbarPlayerPlacement() }
    val state =
        remember {
            WindowState(position = WindowPosition.Absolute(0.dp, 0.dp), size = DpSize(290.dp, 40.dp))
        }
    Window(
        onCloseRequest = {},
        state = state,
        title = "VibeBox",
        visible = placement.ready && !placement.covered,
        undecorated = true,
        resizable = false,
        focusable = false,
        alwaysOnTop = true,
    ) {
        ProgramButtonHidden(placement.ready && !placement.covered)
        MetrolistTheme {
            val colors = MaterialTheme.colorScheme
            LaunchedEffect(window) {
                placement.attach(window, colors.outlineVariant.toArgb())
                while (placement.refresh()) delay(if (placement.dock == PlayerDock.TASKBAR) DOCK_CHECK else FREE_CHECK)
                onLost()
            }
            WindowVisibility(window) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(colors.surfaceContainerLow)
                        .pointerInput(placement) { dragPlayer(placement) },
                ) {
                    when (placement.dock) {
                        PlayerDock.TASKBAR -> DockedPlayer(MetrolistIcons.Outlined.KeyboardArrowUp, 20.dp)
                        PlayerDock.TOP -> DockedPlayer(OpenInFull, 14.dp)
                        PlayerDock.LEFT, PlayerDock.RIGHT -> SidePlayer()
                        PlayerDock.FREE -> FreePlayer()
                    }
                }
            }
        }
    }
}

/**
 * The player stands for the whole program, a second VibeBox button next to it is not needed. The button is back as soon as the
 * player goes away for any reason, otherwise the program could not be reached.
 */
@Composable
private fun ProgramButtonHidden(playerVisible: Boolean) {
    if (!playerVisible) return
    val program = remember { ComposeTrayManager.programHandle() } ?: return
    LaunchedEffect(program) {
        while (true) {
            // Explorer makes the button again when it starts anew.
            WindowsTaskbarButton.hide(program)
            delay(BUTTON_CHECK)
        }
    }
    DisposableEffect(program) {
        onDispose { WindowsTaskbarButton.restore(program) }
    }
}

private val BUTTON_CHECK = 2.seconds
private val DOCK_CHECK = 120.milliseconds
private val FREE_CHECK = 500.milliseconds

/** Moves the real window. The numbers are physical pixels, the same as Windows uses, so 125% needs no rounding tricks. */
internal class TaskbarPlayerPlacement {
    var dock by mutableStateOf(
        if (Settings.shared.taskbarPlayerFree) {
            PlayerDock.entries.firstOrNull { it.name == Settings.shared.taskbarPlayerEdge } ?: PlayerDock.FREE
        } else {
            PlayerDock.TASKBAR
        },
    )
        private set
    var ready by mutableStateOf(false)
        private set

    /** Another program took the whole screen, or the taskbar hid itself. */
    var covered by mutableStateOf(false)
        private set

    private var handle: HWND? = null
    private var grip: Offset? = null
    val isDragged: Boolean get() = grip != null
    private val onTaskbar: Boolean get() = dock == PlayerDock.TASKBAR

    fun attach(
        window: ComposeWindow,
        borderRgb: Int,
    ) {
        if (!window.isDisplayable) window.addNotify()
        val handle = HWND(Pointer(window.windowHandle))
        this.handle = handle
        WindowsTaskbarPlacement.prepare(handle, borderRgb)
        place()
        ready = true
    }

    /** Returns false when Windows has closed the window. */
    fun refresh(): Boolean {
        val handle = handle ?: return true
        if (!WindowsTaskbarPlacement.exists(handle)) return false
        if (grip != null) return true
        place()
        val taskbar = WindowsTaskbarPlacement.taskbar()
        val screen = if (onTaskbar) taskbar?.screen else WindowsTaskbarPlacement.screenOf(handle)
        covered = (onTaskbar && taskbar?.isOnScreen != true) || (screen != null && WindowsTaskbarPlacement.isScreenTaken(screen))
        WindowsTaskbarPlacement.belongTo(handle, taskbar?.handle?.takeIf { onTaskbar })
        if (onTaskbar && !covered && taskbar != null) WindowsTaskbarPlacement.keepAbove(handle, taskbar.handle)
        return true
    }

    private fun place() {
        val handle = handle ?: return
        val taskbar = WindowsTaskbarPlacement.taskbar()
        val area =
            if (onTaskbar && taskbar?.isHorizontal != false) {
                // No taskbar at all: Explorer is starting again, the player waits for it hidden.
                if (taskbar == null) return
                TaskbarPlayerLayout.docked(taskbar, Settings.shared.taskbarPlayerOffset.takeIf { it >= 0 })
            } else {
                val scale = WindowsTaskbarPlacement.scaleOf(handle)
                val saved = Settings.shared.taskbarPlayerPlace.split(',').mapNotNull(String::toIntOrNull)
                val workArea =
                    WindowsTaskbarPlacement.workAreaAt(
                        if (saved.size == 2) Rectangle(saved[0], saved[1], 1, 1) else WindowsTaskbarPlacement.bounds(handle) ?: return,
                    )
                // Without a saved place the player waits in the lower right corner of the desktop.
                val left = saved.getOrNull(0) ?: Int.MAX_VALUE / 2
                val top = saved.getOrNull(1) ?: Int.MAX_VALUE / 2
                if (onTaskbar) dock = PlayerDock.FREE
                if (dock == PlayerDock.FREE || workArea == null) {
                    TaskbarPlayerLayout.free(left, top, scale, workArea)
                } else {
                    TaskbarPlayerLayout.atEdge(dock, left, top, scale, workArea)
                }
            }
        WindowsTaskbarPlacement.move(handle, area)
    }

    fun startDrag(cursor: Point) {
        val area = handle?.let(WindowsTaskbarPlacement::bounds) ?: return
        grip = Offset((cursor.x - area.x) / area.width.toFloat(), (cursor.y - area.y) / area.height.toFloat())
    }

    fun drag(cursor: Point) {
        val handle = handle ?: return
        val grip = grip ?: return
        val taskbar = WindowsTaskbarPlacement.taskbar()?.takeIf { it.isHorizontal }
        val area =
            if (taskbar != null && taskbar.bounds.contains(cursor)) {
                dock = PlayerDock.TASKBAR
                val width = TaskbarPlayerLayout.docked(taskbar, 0).width
                val left = cursor.x - (grip.x * width).toInt()
                TaskbarPlayerLayout.docked(taskbar, TaskbarPlayerLayout.offset(taskbar, Rectangle(left, 0, 0, 0)).coerceAtLeast(0))
            } else {
                val scale = WindowsTaskbarPlacement.scaleOf(handle)
                val workArea = WindowsTaskbarPlacement.workAreaAt(Rectangle(cursor.x, cursor.y, 1, 1))

                fun left(width: Int) = cursor.x - (grip.x * width).toInt()

                fun top(height: Int) = cursor.y - (grip.y * height).toInt()
                val size = TaskbarPlayerLayout.free(0, 0, scale, null)
                // The free form decides even while the player is small, otherwise it would jump between the two at the edge.
                val edge =
                    workArea?.let { TaskbarPlayerLayout.edgeAt(cursor, left(size.width), top(size.height), scale, it) } ?: PlayerDock.FREE
                dock = edge
                if (edge == PlayerDock.FREE || workArea == null) {
                    TaskbarPlayerLayout.free(left(size.width), top(size.height), scale, workArea)
                } else {
                    val small = TaskbarPlayerLayout.atEdge(edge, 0, 0, scale, workArea)
                    TaskbarPlayerLayout.atEdge(edge, left(small.width), top(small.height), scale, workArea)
                }
            }
        WindowsTaskbarPlacement.move(handle, area)
    }

    fun endDrag() {
        if (grip == null) return
        grip = null
        val area = handle?.let(WindowsTaskbarPlacement::bounds) ?: return
        Settings.shared.taskbarPlayerFree = !onTaskbar
        Settings.shared.taskbarPlayerEdge = if (onTaskbar || dock == PlayerDock.FREE) "" else dock.name
        if (onTaskbar) {
            WindowsTaskbarPlacement.taskbar()?.let { Settings.shared.taskbarPlayerOffset = TaskbarPlayerLayout.offset(it, area) }
        } else {
            Settings.shared.taskbarPlayerPlace = "${area.x},${area.y}"
        }
    }

    fun windowOrigin(): Point? = handle?.let(WindowsTaskbarPlacement::bounds)?.location
}

private suspend fun PointerInputScope.dragPlayer(placement: TaskbarPlayerPlacement) {
    // The window moves under the pointer, so only the position on the screen is steady.
    fun cursor(at: Offset): Point? =
        WindowsTaskbarPlacement.cursor()
            ?: placement.windowOrigin()?.let { Point(it.x + at.x.toInt(), it.y + at.y.toInt()) }
    var lastClick: Pair<Long, Point>? = null
    awaitEachGesture {
        // Compose starts this function anew when the window reaches a screen with another scale: the drag goes on.
        val start = if (placement.isDragged) null else cursor(awaitFirstDown().position) ?: return@awaitEachGesture
        while (true) {
            val change = awaitPointerEvent().changes.first()
            if (!change.pressed) break
            val now = cursor(change.position) ?: break
            if (start != null && !placement.isDragged) {
                if (maxOf(abs(now.x - start.x), abs(now.y - start.y)) <= viewConfiguration.touchSlop / 3) continue
                placement.startDrag(start)
            }
            placement.drag(now)
            change.consume()
        }
        if (start != null && !placement.isDragged) {
            // The buttons keep their clicks to themselves, so two quick clicks here are on the player itself.
            val now = System.nanoTime() / 1_000_000
            val previous = lastClick
            val same = previous != null && now - previous.first <= DOUBLE_CLICK && previous.second.distance(start) <= CLICK_SPREAD
            lastClick = if (same) null else now to start
            if (same) ComposeTrayManager.showWindow()
        }
        placement.endDrag()
    }
}

/** The usual double click of Windows: half a second, almost the same place. */
private const val DOUBLE_CLICK = 500L
private const val CLICK_SPREAD = 8.0

@Composable
private fun DockedPlayer(
    openIcon: ImageVector,
    openSize: Dp,
) {
    Row(
        Modifier.fillMaxSize().padding(start = 4.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(32.dp, 6.dp)
        Column(Modifier.weight(1f)) {
            Title(13.sp)
            Spacer(Modifier.height(2.dp))
            PlayerWave(Modifier.fillMaxWidth().height(12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            PreviousButton(28.dp, 18.dp)
            Spacer(Modifier.width(2.dp))
            PlayButton(30.dp, 18.dp)
            Spacer(Modifier.width(2.dp))
            NextButton(28.dp, 18.dp)
            OpenButton(openIcon, openSize)
        }
    }
}

/** The same player standing upright at the left or right edge of the screen. */
@Composable
private fun SidePlayer() {
    Column(
        Modifier.fillMaxSize().padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Cover(36.dp, 7.dp)
        PlayerWave(Modifier.width(32.5.dp).height(14.dp))
        PreviousButton(28.dp, 18.dp)
        PlayButton(32.dp, 20.dp)
        NextButton(28.dp, 18.dp)
        OpenButton(OpenInFull, 14.dp)
    }
}

@Composable
private fun OpenButton(
    icon: ImageVector,
    iconSize: Dp,
) {
    PlayerButton(
        icon,
        stringResource(VibeBoxRes.string.taskbar_player_open),
        26.dp,
        iconSize,
    ) { ComposeTrayManager.showWindow() }
}

@Composable
private fun FreePlayer() {
    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(56.dp, 12.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Title(15.sp)
                Spacer(Modifier.height(2.dp))
                Text(
                    PlayerState.currentTrack
                        ?.artists
                        .orEmpty()
                        .joinToString { it.name },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontSize = 13.sp),
                )
            }
            Spacer(Modifier.width(4.dp))
            PlayerButton(
                OpenInFull,
                stringResource(VibeBoxRes.string.taskbar_player_open),
                32.dp,
                16.dp,
            ) { ComposeTrayManager.showWindow() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerWave(Modifier.weight(1f).height(32.dp))
            Spacer(Modifier.width(12.dp))
            PreviousButton(32.dp, 20.dp)
            Spacer(Modifier.width(4.dp))
            PlayButton(38.dp, 22.dp)
            Spacer(Modifier.width(4.dp))
            NextButton(32.dp, 20.dp)
        }
    }
}

@Composable
private fun Cover(
    size: Dp,
    radius: Dp,
) {
    AsyncImage(
        url = PlayerState.currentArtworkUrl ?: "",
        artworkPreview = PlayerState.artworkPreview,
        modifier = Modifier.size(size).clip(RoundedCornerShape(radius)),
        shape = RoundedCornerShape(radius),
    )
}

@Composable
private fun Title(size: TextUnit) {
    Text(
        PlayerState.currentTrack?.title.orEmpty(),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.titleSmall.copy(fontSize = size, lineHeight = size * 1.2f, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
private fun PlayButton(
    size: Dp,
    iconSize: Dp,
) {
    val playing = PlayerState.isPlaying
    PlayerButton(
        if (playing) MetrolistIcons.Rounded.Pause else MetrolistIcons.Rounded.PlayArrow,
        stringResource(if (playing) Res.string.pause else Res.string.play),
        size,
        iconSize,
        background = MaterialTheme.colorScheme.primary,
        tint = MaterialTheme.colorScheme.onPrimary,
        enabled = !ListenTogetherState.isListenTogetherGuest(),
    ) { PlayerState.togglePlay() }
}

@Composable
private fun PreviousButton(
    size: Dp,
    iconSize: Dp,
) {
    PlayerButton(
        MetrolistIcons.Rounded.SkipPrevious,
        stringResource(Res.string.previous),
        size,
        iconSize,
        enabled = PlayerState.canSkipPrevious && !ListenTogetherState.isListenTogetherGuest(),
    ) { PlayerState.skipPrevious() }
}

@Composable
private fun NextButton(
    size: Dp,
    iconSize: Dp,
) {
    PlayerButton(
        MetrolistIcons.Rounded.SkipNext,
        stringResource(Res.string.next),
        size,
        iconSize,
        enabled = !ListenTogetherState.isListenTogetherGuest(),
    ) { PlayerState.skipNext() }
}

@Composable
private fun PlayerButton(
    icon: ImageVector,
    label: String,
    size: Dp,
    iconSize: Dp,
    background: Color = Color.Transparent,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(iconSize), tint = tint)
    }
}

/** The song as a sound wave: the played part is lit and moves a little while the music plays. */
@Composable
private fun PlayerWave(modifier: Modifier) {
    val position by PlayerState.playbackPosition.collectAsState()
    val duration by PlayerState.playbackDuration.collectAsState()
    val playing = PlayerState.isPlaying
    var beat by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        // Ten steps a second look alive and cost almost nothing while other programs work.
        while (playing) {
            delay(WAVE_STEP)
            beat += 0.4f
        }
    }
    val lit = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f)
    Canvas(modifier) {
        val bar = 2.5.dp.toPx()
        // A window that is being closed has no height for a moment.
        if (size.height < bar) return@Canvas
        val step = 5.dp.toPx()
        val count = ((size.width + step - bar) / step).toInt().coerceAtLeast(2)
        val head = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) * count else 0f
        repeat(count) { i ->
            val glow = (head - i).coerceIn(0f, 1f)
            val dance = if (playing) sin(beat + i * 1.7f) * 0.2f * glow else 0f
            val tall = (size.height * (0.3f + abs(sin(i * 0.9f)) * 0.5f + dance)).coerceIn(bar, size.height)
            drawRoundRect(
                color = lerp(rest, lit, glow),
                topLeft = Offset(i * step, (size.height - tall) / 2),
                size = Size(bar, tall),
                cornerRadius = CornerRadius(bar / 2),
            )
        }
    }
}

private val WAVE_STEP = 100.milliseconds

/** Two arrows that pull the small player out to the full program. */
private val OpenInFull: ImageVector by lazy {
    ImageVector
        .Builder("OpenInFull", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            pathData = PathParser().parsePathString("M14 4H20V10M20 4L13.5 10.5M10 20H4V14M4 20L10.5 13.5").toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
