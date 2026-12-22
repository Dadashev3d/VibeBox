package com.metrolist.desktop.ui.vibe

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.metrolist.desktop.generated.resources.vibebox_logo
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.app_name
import com.metrolist.shared.generated.resources.close
import com.metrolist.shared.generated.resources.done
import com.metrolist.shared.generated.resources.drag_to_reorder_x
import com.metrolist.shared.generated.resources.edit_sidebar
import com.metrolist.shared.generated.resources.expand_sidebar
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.navigation.AdaptiveNavigationItem
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import com.metrolist.desktop.generated.resources.Res as VibeBoxRes

private val ItemHeight = 48.dp
private val ItemGap = 4.dp
private val ExpandedWidth = 224.dp
private val CollapsedWidth = 76.dp

/** The menu on the left. One amber mark slides between the pages instead of jumping. */
@Composable
internal fun VibeSidebar(
    items: List<AdaptiveNavigationItem<String>>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    expanded: Boolean,
    onToggle: () -> Unit,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    onReorder: (List<String>) -> Unit,
    onToggleVisibility: (String) -> Unit,
    background: Color,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val width by animateDpAsState(if (expanded) ExpandedWidth else CollapsedWidth, VibeMotion.normal())
    val labels = animateFloatAsState(if (expanded) 1f else 0f, VibeMotion.color())
    val visible = items.filter { it.visible }
    val selected = visible.indexOfFirst { it.key == selectedKey }
    Column(
        modifier
            .width(width)
            .fillMaxHeight()
            .background(background)
            .clipToBounds()
            .padding(horizontal = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (expanded) {
                Image(
                    painterResource(VibeBoxRes.drawable.vibebox_logo),
                    null,
                    Modifier.padding(start = 8.dp).size(30.dp).clip(RoundedCornerShape(9.dp)),
                )
                Text(
                    stringResource(Res.string.app_name),
                    Modifier.weight(1f).padding(start = 12.dp).graphicsLayer { alpha = labels.value },
                    color = colors.onSurface,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            VibeIconButton(
                if (expanded) MetrolistIcons.AutoMirrored.Filled.MenuOpen else MetrolistIcons.Default.Menu,
                stringResource(if (expanded) Res.string.close else Res.string.expand_sidebar),
                onToggle,
                if (expanded) Modifier else Modifier.padding(start = 6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        if (editing) {
            SidebarEditor(items, onReorder, onToggleVisibility, Modifier.weight(1f))
        } else {
            Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (selected >= 0) {
                    val top = remember { Animatable(selected.toFloat()) }
                    LaunchedEffect(selected) { top.animateTo(selected.toFloat(), VibeMotion.normal()) }
                    Box(
                        Modifier
                            .graphicsLayer { translationY = top.value * (ItemHeight + ItemGap).toPx() }
                            .fillMaxWidth()
                            .height(ItemHeight)
                            .background(colors.primary.copy(alpha = 0.14f), RoundedCornerShape(16.dp)),
                    ) {
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .size(4.dp, 22.dp)
                                .background(colors.primary, RoundedCornerShape(2.dp)),
                        )
                    }
                }
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ItemGap)) {
                    visible.forEach { item ->
                        SidebarItem(item, item.key == selectedKey, { labels.value }) { onSelect(item.key) }
                    }
                }
            }
        }
        if (editing) {
            Box(
                Modifier
                    .padding(bottom = 10.dp)
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.primary)
                    .clickable(role = Role.Button) { onEditingChange(false) }
                    .pointerHoverIcon(PointerIcon.Hand),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(Res.string.done), color = colors.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            VibeIconButton(
                MetrolistIcons.Default.Edit,
                stringResource(Res.string.edit_sidebar),
                { onEditingChange(true) },
                Modifier.padding(start = 6.dp, bottom = 10.dp),
                iconSize = 18.dp,
            )
        }
    }
}

/** Which pages the menu shows and in what order: a check mark hides a page, the handle drags it. */
@Composable
private fun SidebarEditor(
    items: List<AdaptiveNavigationItem<String>>,
    onReorder: (List<String>) -> Unit,
    onToggleVisibility: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val keys = items.map { it.key }
    var order by remember(keys) { mutableStateOf(keys) }
    val listState = rememberLazyListState()
    val reorder =
        rememberReorderableLazyListState(listState) { from, to ->
            order = order.toMutableList().apply { add(to.index, removeAt(from.index)) }
        }
    LaunchedEffect(reorder.isAnyItemDragging) {
        if (!reorder.isAnyItemDragging && order != keys) onReorder(order)
    }
    LazyColumn(modifier.fillMaxWidth(), listState, verticalArrangement = Arrangement.spacedBy(ItemGap)) {
        items(order.mapNotNull { key -> items.firstOrNull { it.key == key } }, key = { it.key }) { item ->
            ReorderableItem(reorder, key = item.key) { dragging ->
                val lift = animateFloatAsState(if (dragging) 1.03f else 1f, VibeMotion.fast())
                val tint = if (item.visible) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
                Row(
                    Modifier
                        .graphicsLayer {
                            scaleX = lift.value
                            scaleY = lift.value
                        }.fillMaxWidth()
                        .height(ItemHeight)
                        .background(
                            if (dragging) colors.surfaceContainerHigh else colors.onSurface.copy(alpha = 0.05f),
                            RoundedCornerShape(16.dp),
                        ).padding(start = 10.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(item.icon, null, Modifier.size(20.dp), tint)
                    Text(
                        item.label,
                        Modifier.weight(1f).padding(start = 8.dp),
                        color = tint,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Checkbox(item.visible, { onToggleVisibility(item.key) }, Modifier.size(32.dp))
                    Icon(
                        MetrolistIcons.Default.DragIndicator,
                        stringResource(Res.string.drag_to_reorder_x, item.label),
                        Modifier.draggableHandle().pointerHoverIcon(PointerIcon.Hand).size(22.dp),
                        colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SidebarItem(
    item: AdaptiveNavigationItem<String>,
    selected: Boolean,
    labelAlpha: () -> Float,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused = interactions.collectIsKeyboardFocused()
    val tint by animateColorAsState(
        if (selected) {
            colors.primary
        } else if (hovered) {
            colors.onSurface
        } else {
            colors.onSurfaceVariant
        },
        VibeMotion.color(),
    )
    val fill by animateColorAsState(
        colors.onSurface.copy(alpha = if (focused) 0.12f else if (hovered && !selected) 0.06f else 0f),
        VibeMotion.color(),
    )
    val shift = animateFloatAsState(if (hovered && !selected) 1f else 0f, VibeMotion.fast())
    Row(
        Modifier
            .fillMaxWidth()
            .height(ItemHeight)
            .clip(RoundedCornerShape(16.dp))
            .background(fill)
            .selectable(selected, interactions, ripple(), role = Role.Tab, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (selected) item.selectedIcon else item.icon,
            item.label,
            Modifier.size(24.dp).vibeScale(interactions, hovered = 1.12f, pressed = 0.85f),
            tint,
        )
        Text(
            item.label,
            Modifier
                .padding(start = 14.dp)
                .graphicsLayer {
                    alpha = labelAlpha()
                    translationX = shift.value * 3.dp.toPx()
                },
            color = tint,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}
