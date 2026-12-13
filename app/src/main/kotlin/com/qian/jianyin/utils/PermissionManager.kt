package com.qian.jianyin

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.rememberMultiplePermissionsState

/**
 * 权限管理类
 * 用于检查和申请应用所需的权限
 */
object PermissionManager {
    private const val PREFS_NAME = "permission_state"
    private const val KEY_INITIAL_REQUESTED = "initial_requested"
    private const val KEY_PLAYBACK_NOTIFICATION_REQUESTED = "playback_notification_requested"

    /**
     * 获取应用需要的危险权限列表
     */
    fun getRequiredPermissions(): List<String> {
        val permissions = mutableListOf<String>()
        
        // 存储权限
        if (Build.VERSION.SDK_INT <= 32) {
            permissions.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT <= 28) {
            permissions.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            permissions.add(Manifest.permission.READ_MEDIA_AUDIO)
            permissions.add(Manifest.permission.READ_MEDIA_IMAGES)
        }
        
        // 通知权限
        if (Build.VERSION.SDK_INT >= 33) {
            permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        
        return permissions
    }
    
    /**
     * 检查是否需要申请MANAGE_EXTERNAL_STORAGE权限
     */
    fun needsManageExternalStoragePermission(): Boolean {
        return Build.VERSION.SDK_INT >= 30
    }
    
    /**
     * 检查是否已授予MANAGE_EXTERNAL_STORAGE权限
     */
    fun hasManageExternalStoragePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    /** 主页是否已经统一申请过一次基础权限。 */
    fun hasRequestedInitialPermissions(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_INITIAL_REQUESTED, false)

    /** 先落盘再拉起系统框，避免重组或冷启动后重复申请。 */
    fun markInitialPermissionsRequested(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_INITIAL_REQUESTED, true).commit()
    }

    fun hasNotificationPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    /** 通知被拒后，第一次真正开始播放时再申请一次。 */
    fun shouldRequestNotificationForPlayback(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !hasNotificationPermission(context) &&
            !context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_PLAYBACK_NOTIFICATION_REQUESTED, false)

    fun markPlaybackNotificationRequested(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_PLAYBACK_NOTIFICATION_REQUESTED, true).commit()
    }

    /**
     * 下载前的存储检查。自定义 SAF 目录自带授权；默认公共目录在 Android 11+
     * 需要「所有文件访问」，没开就跳到系统页，由用户回来重试下载。
     */
    fun ensureDownloadStorage(context: Context, customUri: Uri?): Boolean {
        if (customUri != null && customUri.toString().isNotBlank()) return true
        if (!needsManageExternalStoragePermission() || hasManageExternalStoragePermission(context)) {
            return true
        }
        Toast.makeText(
            context,
            "默认目录下载需要「所有文件访问」权限，允许后回来再点一次下载",
            Toast.LENGTH_LONG
        ).show()
        openManageExternalStorageSettings(context)
        return false
    }
    
    /**
     * 跳转到MANAGE_EXTERNAL_STORAGE权限设置页面
     */
    fun openManageExternalStorageSettings(context: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
        intent.data = Uri.fromParts("package", context.packageName, null)
        context.startActivity(intent)
    }
}

/**
 * 权限检查和申请组件
 */
@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun PermissionCheck() {
    val context = LocalContext.current
    val permissions = remember { PermissionManager.getRequiredPermissions() }
    val permissionState = rememberMultiplePermissionsState(permissions = permissions)
    
    // 只在整个安装周期内自动申请一次；之后由播放、下载、桌面歌词等入口按需申请。
    LaunchedEffect(Unit) {
        if (!PermissionManager.hasRequestedInitialPermissions(context)) {
            PermissionManager.markInitialPermissionsRequested(context)
            val hasMissingPermission = permissions.any { permission ->
                ContextCompat.checkSelfPermission(
                    context,
                    permission
                ) != PackageManager.PERMISSION_GRANTED
            }
            if (hasMissingPermission) {
                permissionState.launchMultiplePermissionRequest()
            }
        }
    }
}

/**
 * 第一次开始播放时补申请通知权限；主页统一申请里已经允许或被永久拒绝时不会打扰。
 */
@Composable
fun PlaybackNotificationPermissionCheck(vm: MusicViewModel) {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val isPlaying = vm.isPlaying.value
    val song = vm.currentSong.value

    LaunchedEffect(isPlaying, song?.id, song?.url) {
        if (isPlaying && song != null && PermissionManager.shouldRequestNotificationForPlayback(context)) {
            PermissionManager.markPlaybackNotificationRequested(context)
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
