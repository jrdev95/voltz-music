package player.features

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import player.designsystem.look

/**
 * Lista que muda de ordem pela alça. Durante o arraste a ordem é só visual; [onMove] é chamado uma
 * vez, ao soltar. [row] recebe o modificador da linha e o da alça.
 */
@Composable
internal fun <T> ReorderableList(
    items: List<T>,
    key: (T) -> Long,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(),
    header: (@Composable () -> Unit)? = null,
    row: @Composable (item: T, rowModifier: Modifier, handle: Modifier) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val currentItems by rememberUpdatedState(items)
    val currentOnMove by rememberUpdatedState(onMove)
    val headerCount = if (header == null) 0 else 1
    val drag = remember(state) { DragState(state, scope, headerCount, key) }

    LazyColumn(modifier, state, contentPadding) {
        if (header != null) item(key = "header") { header() }
        val shown = drag.preview ?: items
        itemsIndexed(shown, key = { _, item -> key(item) }) { index, item ->
            val id = key(item)
            val dragging = drag.draggedKey == id
            row(
                item,
                if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = drag.offset }.background(look.colors.background) else Modifier.animateItem(),
                Modifier
                    .pointerInput(id) {
                        detectDragGestures(
                            onDragStart = { drag.start(currentItems, id) },
                            onDrag = { change, amount ->
                                change.consume()
                                drag.moveBy(amount.y)
                            },
                            onDragEnd = { drag.finish(currentOnMove) },
                            onDragCancel = { drag.cancel() },
                        )
                    }
                    .semantics {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction("Mover para cima") { currentOnMove(index, index - 1); true }
                                .takeIf { index > 0 },
                            CustomAccessibilityAction("Mover para baixo") { currentOnMove(index, index + 1); true }
                                .takeIf { index < shown.lastIndex },
                        )
                    },
            )
        }
    }
}

private class DragState<T>(
    private val list: LazyListState,
    private val scope: CoroutineScope,
    private val headerCount: Int,
    private val key: (T) -> Long,
) {
    var preview by mutableStateOf<List<T>?>(null)
        private set
    var draggedKey by mutableStateOf<Long?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set
    private var from = 0
    private var to = 0

    fun start(items: List<T>, id: Long) {
        from = items.indexOfFirst { key(it) == id }
        if (from < 0) return
        to = from
        offset = 0f
        preview = items
        draggedKey = id
    }

    fun moveBy(distance: Float) {
        val items = preview ?: return
        offset += distance
        val layout = list.layoutInfo
        val dragged = layout.visibleItemsInfo.firstOrNull { it.key == draggedKey } ?: return
        // A lista ainda não foi redesenhada depois da última troca.
        if (dragged.index != to + headerCount) return

        val middle = dragged.offset + offset + dragged.size / 2
        val target = layout.visibleItemsInfo.firstOrNull {
            it.index >= headerCount && it.key != draggedKey && middle >= it.offset && middle < it.offset + it.size
        }
        if (target != null) {
            offset += dragged.offset - target.offset
            // Sem isto, a lista rola junto quando a primeira linha visível troca de lugar.
            if (minOf(dragged.index, target.index) <= list.firstVisibleItemIndex) {
                list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
            }
            to = target.index - headerCount
            preview = items.toMutableList().apply { add(to, removeAt(dragged.index - headerCount)) }
        }
        val top = dragged.offset + offset
        val overflow = when {
            top < layout.viewportStartOffset -> top - layout.viewportStartOffset
            top + dragged.size > layout.viewportEndOffset -> top + dragged.size - layout.viewportEndOffset
            else -> 0f
        }
        if (overflow != 0f) scope.launch { offset += list.scrollBy(overflow.coerceIn(-MAX_SCROLL, MAX_SCROLL)) }
    }

    fun finish(onMove: (Int, Int) -> Unit) {
        if (draggedKey != null && from != to) onMove(from, to)
        cancel()
    }

    fun cancel() {
        draggedKey = null
        preview = null
        offset = 0f
    }

    private companion object { const val MAX_SCROLL = 40f }
}
