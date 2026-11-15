package com.tub.code.md.utils

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast

/**
 * 统一的外部存储权限设置入口。
 *
 * 兼容性策略：
 * 1. Android 11+ 优先 ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION
 * 2. 失败（部分国产 ROM 无对应 Activity）时回退 ACTION_APPLICATION_DETAILS_SETTINGS
 * 3. 再失败则 Toast 提示手动授权
 */
fun openStoragePermissionSettings(context: Context) {
    val pkg = context.packageName
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            intent.data = Uri.parse("package:$pkg")
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // 回退到通用应用详情页
        } catch (_: Exception) {
            // 某些 ROM 抛 SecurityException / IllegalArgumentException，一并回退
        }
    }
    try {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        intent.data = Uri.parse("package:$pkg")
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(
            context,
            "无法打开系统设置，请手动前往「设置 → 应用 → 权限」授予存储权限",
            Toast.LENGTH_LONG
        ).show()
    }
}
