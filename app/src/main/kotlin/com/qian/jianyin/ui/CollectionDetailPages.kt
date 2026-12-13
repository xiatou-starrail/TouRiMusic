package com.qian.jianyin

import androidx.compose.runtime.Composable
import com.qian.jianyin.MusicViewModel

/**
 * 专辑 / 歌手页的目标
 * 独立页面由 Activity 根层承载，避免和播放器覆盖层互相嵌套
 */
sealed class CollectionTarget {
    data class Album(val id: String) : CollectionTarget()
    data class Artist(val id: String) : CollectionTarget()
}

/**
 * 专辑 / 歌手详情页入口：两条路径都用 mochi 组件重写过
 *
 * @param target 目标对象
 * @param vm 音乐视图模型
 * @param onBack 返回回调
 * @param onOpenAlbum 专辑页里点别人的专辑（保留参数兼容旧调用）
 * @param onOpenArtist 专辑页里点艺人行进歌手页
 */
@Composable
fun CollectionDetailPage(
    target: CollectionTarget,
    vm: MusicViewModel,
    onBack: () -> Unit,
    onOpenAlbum: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {}
) {
    when (target) {
        is CollectionTarget.Artist -> MochiArtistPage(
            artistId = target.id,
            vm = vm,
            onBack = onBack,
            onOpenAlbum = onOpenAlbum
        )

        is CollectionTarget.Album -> MochiAlbumPage(
            albumId = target.id,
            vm = vm,
            onBack = onBack,
            onOpenArtist = onOpenArtist
        )
    }
}

/** 页面栈最多叠几层：歌手 → 专辑 → 歌手 这样的来回够用 */
internal const val CollectionMaxDepth = 4

/** 详情页在导航栈里的路由，形如 `album/<id>` / `artist/<id>` */
internal fun CollectionTarget.toRoute(): String = when (this) {
    is CollectionTarget.Album -> AppRoutes.album(id)
    is CollectionTarget.Artist -> AppRoutes.artist(id)
}

/** 路由还原成详情页的目标对象 */
internal fun String.toCollectionTarget(): CollectionTarget? = when {
    startsWith(AppRoutes.AlbumPrefix) -> CollectionTarget.Album(removePrefix(AppRoutes.AlbumPrefix))
    startsWith(AppRoutes.ArtistPrefix) -> CollectionTarget.Artist(removePrefix(AppRoutes.ArtistPrefix))
    else -> null
}
