package com.qian.jianyin

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * 下载状态管理类
 * 用于跟踪下载进度和状态
 */
object DownloadStateManager {
    // 下载状态
    var isDownloading by mutableStateOf(false)
    var currentSongIndex by mutableStateOf(0)
    var totalSongs by mutableStateOf(0)
    var currentProgress by mutableStateOf(0f)
    var currentSongName by mutableStateOf("")
    var errorMessage by mutableStateOf("")
    var isCancelled by mutableStateOf(false)
        private set
    /** 下载成功后自增，列表里的「已下载」徽章据此重新检查文件。 */
    var downloadedVersion by mutableStateOf(0)
        private set
    
    /**
     * 重置下载状态
     */
    fun resetState() {
        isDownloading = false
        currentSongIndex = 0
        totalSongs = 0
        currentProgress = 0f
        currentSongName = ""
        errorMessage = ""
        isCancelled = false
    }
    
    /**
     * 开始下载
     */
    fun startDownload(total: Int) {
        DownloadCancellation.begin()
        isDownloading = true
        isCancelled = false
        totalSongs = total
        currentSongIndex = 0
        currentProgress = 0f
        currentSongName = ""
        errorMessage = ""
    }
    
    /**
     * 更新当前下载歌曲
     */
    fun updateCurrentSong(index: Int, songName: String) {
        currentSongIndex = index
        currentSongName = songName
        currentProgress = 0f
    }
    
    /**
     * 更新下载进度
     */
    fun updateProgress(progress: Float) {
        currentProgress = progress
    }
    
    /**
     * 下载完成
     */
    fun downloadComplete() {
        isDownloading = false
        isCancelled = false
        currentProgress = 1f
        downloadedVersion++
    }

    /** 用户主动取消：先断网，再由下载协程回滚半截文件并结束。 */
    fun cancelDownload() {
        if (!isDownloading || isCancelled) return
        isCancelled = true
        DownloadCancellation.cancel()
    }

    /** 下载协程已经退出，可以安全关掉弹窗。 */
    fun downloadCancelled() {
        isDownloading = false
        isCancelled = true
        currentProgress = 0f
        errorMessage = ""
    }
    
    /**
     * 下载失败
     */
    fun downloadFailed(message: String) {
        isDownloading = false
        isCancelled = false
        errorMessage = message
    }
}
