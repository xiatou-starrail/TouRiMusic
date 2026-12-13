package com.qian.jianyin

/**
 * 应用内所有 Mochi 导航路由的唯一来源。
 *
 * 路由归属：
 * - Home / Recommend / Library 是三个根 tab 各自的容器栈；
 * - Playlist 可以出现在三个容器栈里，返回时只退当前容器；
 * - Settings 和它的子页属于 Library 容器栈；
 * - Album / Artist 属于 Activity 根层 collection 栈。
 */
internal object AppRoutes {
    const val Home = "home"
    const val Recommend = "recommend"
    const val Library = "library"

    const val Stats = "stats"

    const val PlaylistPrefix = "playlist/"
    fun playlist(id: String): String = PlaylistPrefix + id
    fun isPlaylist(route: String): Boolean = route.startsWith(PlaylistPrefix)

    const val GroupPrefix = "group/"
    const val GroupNetease = GroupPrefix + "netease"
    const val GroupBili = GroupPrefix + "bili"
    fun isGroup(route: String): Boolean = route.startsWith(GroupPrefix)
    fun isBiliGroup(route: String): Boolean = route == GroupBili

    const val Settings = "settings"
    const val SettingsAccounts = "settings/accounts"
    const val SettingsPlayer = "settings/player"
    const val SettingsQuality = "settings/quality"
    const val SettingsAbout = "settings/about"
    fun isSettings(route: String): Boolean = route == Settings || route.startsWith("$Settings/")

    const val CollectionRoot = "collections"

    const val AlbumPrefix = "album/"
    const val ArtistPrefix = "artist/"
    fun album(id: String): String = AlbumPrefix + id
    fun artist(id: String): String = ArtistPrefix + id
}
