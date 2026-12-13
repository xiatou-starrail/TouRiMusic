package com.qian.jianyin.ui.components

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.CancellationException

private const val CoverCrossfadeMs = 300

/**
 * 播放器内共享的已解码封面。
 *
 * 大封面和歌词页小封面是两份独立的 [CrossfadeCover]，共享元素切换时新实例会晚一帧才开始加载。
 * 把已经加载成功的 Painter 留在播放器作用域里，新实例首帧就能直接画出来，不会闪纯色占位。
 * 只在主线程读写，按最近使用保留少量条目。
 */
internal class CoverPainterCache {
    private val painters = object : LinkedHashMap<String, Painter>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Painter>?): Boolean =
            size > 8
    }

    var lastPainter: Painter? = null
        private set

    fun get(url: String): Painter? = painters[url]

    fun put(url: String, painter: Painter) {
        painters[url] = painter
        lastPainter = painter
    }
}

@Composable
internal fun rememberCoverPainterCache(): CoverPainterCache = remember { CoverPainterCache() }

/**
 * 封面加载完成后再换图，避免 Coil 的 crossfade 在新图解码期间先露出占位。
 *
 * 思路和 Cirro 的 PlayerCoverCrossfade 一致：current 只在新图真正成功后才更新；
 * 旧图先留在 visible 列表里，随后两张图在 Offscreen 图层中用 BlendMode.Plus 互补淡入。
 */
@Composable
internal fun CrossfadeCover(
    url: String,
    placeholder: Painter,
    cache: CoverPainterCache? = null,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val imageLoader = context.imageLoader
    var loadedUrl by remember { mutableStateOf<String?>(null) }
    var loaded by remember {
        mutableStateOf(cache?.get(url) ?: cache?.lastPainter ?: placeholder)
    }

    LaunchedEffect(url, imageLoader, cache) {
        if (loadedUrl == url) return@LaunchedEffect
        cache?.get(url)?.let { cached ->
            loaded = cached
            loadedUrl = url
            return@LaunchedEffect
        }
        if (url.isBlank()) {
            loaded = cache?.lastPainter ?: placeholder
            loadedUrl = url
            return@LaunchedEffect
        }

        val result = try {
            imageLoader.execute(ImageRequest.Builder(context).data(url).build())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (result is SuccessResult && loadedUrl != url) {
            val painter = result.drawable.toCoverPainter()
            cache?.put(url, painter)
            loaded = painter
            loadedUrl = url
        }
    }

    val transition = updateTransition(loaded, label = "CoverCrossfade")
    CrossfadeContent(transition, contentScale, modifier.fillMaxSize())
}

@Composable
private fun CrossfadeContent(
    transition: Transition<Painter>,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    val visible = remember(transition) { mutableStateListOf(transition.currentState) }
    if (transition.currentState == transition.targetState) {
        visible.removeAll { it != transition.targetState }
    }
    if (transition.targetState !in visible) {
        visible.add(transition.targetState)
    }

    val images = visible.map { shown ->
        key(shown) {
            shown to transition.animateFloat(
                transitionSpec = { tween(CoverCrossfadeMs) },
                label = "CoverImageAlpha"
            ) { if (it == shown) 1f else 0f }
        }
    }

    if (transition.currentState == transition.targetState && !transition.isRunning) {
        Image(
            painter = transition.targetState,
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier
        )
        return
    }

    Box(
        modifier = modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        }
    ) {
        images.forEach { (shown, alpha) ->
            key(shown) {
                Image(
                    painter = shown,
                    contentDescription = null,
                    contentScale = contentScale,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            this.alpha = alpha.value
                            blendMode = BlendMode.Plus
                        }
                )
            }
        }
    }
}

private fun Drawable.toCoverPainter(): Painter =
    BitmapPainter(((this as? BitmapDrawable)?.bitmap ?: toBitmap()).asImageBitmap())
