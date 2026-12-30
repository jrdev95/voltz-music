package player.features

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import player.designsystem.AppTheme
import player.designsystem.CoverColors
import player.designsystem.DetailText
import player.designsystem.look
import kotlin.math.absoluteValue

internal class HeroItem(val cover: Cover, val title: String, val detail: String?, val open: () -> Unit)

/**
 * Capas grandes, uma por vez, com as vizinhas aparecendo. O fundo pega a cor da capa do meio.
 * As capas nunca são cortadas nem cobertas, porque as do Spotify precisam ficar inteiras.
 */
@Composable
internal fun Hero(items: List<HeroItem>) {
    if (items.isEmpty()) return
    val look = look
    val pager = rememberPagerState { items.size }
    val scope = rememberCoroutineScope()
    val loader = LocalArtworkLoader.current
    var colors by remember { mutableStateOf<CoverColors?>(null) }
    val focus = items.getOrNull(pager.settledPage)?.cover
    LaunchedEffect(focus) {
        val image = focus?.let { loader.load(it, large = false) } ?: return@LaunchedEffect
        colors = withContext(Dispatchers.Default) { CoverColors.from(image) }
    }
    val clear = Color.Transparent
    val tint by animateColorAsState(
        colors?.first?.let { tone ->
            when (look.theme) {
                AppTheme.HYPER -> if (look.dark) tone.at(0.6f, 0.15f).copy(alpha = 0.75f) else tone.at(0.84f, 0.11f)
                AppTheme.MATERIAL -> if (look.dark) tone.at(0.34f, 0.07f) else tone.at(0.88f, 0.06f)
                AppTheme.NOTHING -> clear
            }
        } ?: if (look.theme == AppTheme.MATERIAL) look.colors.card else clear,
        tween(500),
    )
    Column(
        Modifier.fillMaxWidth().drawBehind {
            when (look.theme) {
                AppTheme.HYPER -> {
                    val middle = Offset(size.width / 2, size.height * 0.42f)
                    val reach = size.width * 0.72f
                    // Achatado para acabar antes do alto da lista, onde seria cortado em linha reta.
                    scale(1f, (middle.y + 44.dp.toPx()) / reach, middle) {
                        drawRect(
                            Brush.radialGradient(listOf(tint, tint.copy(alpha = 0f)), middle, reach),
                            Offset(0f, middle.y - reach), Size(size.width, reach * 2),
                        )
                    }
                }
                AppTheme.MATERIAL -> drawRoundRect(tint, Offset(16.dp.toPx(), 0f), Size(size.width - 32.dp.toPx(), size.height), CornerRadius(40.dp.toPx()))
                AppTheme.NOTHING -> Unit
            }
        }.padding(vertical = if (look.theme == AppTheme.MATERIAL) 20.dp else 8.dp),
    ) {
        BoxWithConstraints {
            val side = minOf(maxWidth * 0.7f, 380.dp)
            HorizontalPager(
                pager, contentPadding = PaddingValues(horizontal = (maxWidth - side) / 2), pageSpacing = 10.dp, beyondViewportPageCount = 1,
                flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = spring(0.95f, 260f)),
                key = { items[it].cover.uri + it },
            ) { page ->
                val item = items[page]
                fun away() = (pager.currentPage - page + pager.currentPageOffsetFraction).absoluteValue.coerceAtMost(1f)
                Column(
                    // O toque na capa do lado a traz para o meio.
                    Modifier.clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                        if (page == pager.currentPage) item.open() else scope.launch { pager.animateScrollToPage(page, animationSpec = spring(1f, 240f)) }
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Artwork(
                        item.cover,
                        Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer {
                            val scale = 1 - 0.14f * away()
                            scaleX = scale
                            scaleY = scale
                        },
                        CoverSize.CARD,
                    )
                    Column(
                        Modifier.fillMaxWidth().padding(top = 14.dp).graphicsLayer { alpha = (1 - away() * 1.8f).coerceAtLeast(0f) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            item.title, style = look.type.item.copy(fontSize = 21.sp, lineHeight = 26.sp), textAlign = TextAlign.Center,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        DetailText(item.detail.orEmpty(), Modifier.padding(top = 2.dp))
                    }
                }
            }
        }
        Dots(items.size) { pager.currentPage + pager.currentPageOffsetFraction }
    }
}

/** Onde a pessoa está no carrossel: blocos no Nothing, pílula que anda nos outros. */
@Composable
private fun Dots(count: Int, position: () -> Float) {
    if (count < 2) return
    val look = look
    val nothing = look.theme == AppTheme.NOTHING
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.Center) {
        Box(
            Modifier.padding(horizontal = 24.dp).height(6.dp).fillMaxWidth().clip(RoundedCornerShape(if (nothing) 0.dp else 3.dp)).drawBehind {
                val dot = 6.dp.toPx()
                val gap = if (nothing) 3.dp.toPx() else 6.dp.toPx()
                val long = if (nothing) dot else 20.dp.toPx()
                val whole = count * (dot + gap) - gap + (long - dot)
                var x = (size.width - whole) / 2
                val at = position()
                repeat(count) { i ->
                    val near = (1 - (at - i).absoluteValue).coerceIn(0f, 1f)
                    val width = dot + (long - dot) * near
                    val color = androidx.compose.ui.graphics.lerp(look.colors.track, if (nothing) look.colors.accent else look.colors.text, near)
                    drawRoundRect(color, Offset(x, 0f), Size(width, dot), CornerRadius(if (nothing) 0f else dot / 2))
                    x += width + gap
                }
            },
        )
    }
}
