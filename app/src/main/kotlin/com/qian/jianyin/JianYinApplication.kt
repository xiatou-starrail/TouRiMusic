package com.qian.jianyin

import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import coil.Coil
import com.qian.jianyin.netease.api.NeteaseApiService
import com.qian.jianyin.sync.PlaylistChangeSync
import com.tencent.bugly.crashreport.CrashReport

class JianYinApplication : Application() {

    companion object {
        private const val TAG = "JianYinApplication"
        private const val BUGLY_APP_ID = "81f8233059"
    }

    override fun onCreate() {
        super.onCreate()
        // initBugly() // 原作者账号，不接入
        // 歌单加歌/删歌同步回网易云账号：先初始化 cookie，再注册监听
        NeteaseApiService.init(this)
        PlaylistChangeSync.install(this)
    }

    /**
     * 系统内存吃紧时先把图片缓存让出去。
     *
     * 封面位图的像素走 native heap，留着不用只会被压进 zram，
     * 进程的 swap 越大越容易被 LMK 挑中，后台放歌被杀的根子就在这。
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            dropImageCaches(level)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        dropImageCaches(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }

    private fun dropImageCaches(level: Int) {
        runCatching { Coil.imageLoader(this).memoryCache?.clear() }
            .onFailure { Log.w(TAG, "清理图片内存缓存失败: ${it.message}") }
        Log.d(TAG, "onTrimMemory(level=$level)，图片内存缓存已清空")
    }

    private fun initBugly() {
        try {
            CrashReport.initCrashReport(
                applicationContext,
                BUGLY_APP_ID,
                BuildConfig.DEBUG
            )
            Log.d(TAG, "Bugly 初始化成功")
        } catch (e: Exception) {
            Log.e(TAG, "Bugly 初始化失败", e)
        }
    }
}
