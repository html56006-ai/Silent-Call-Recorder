package com.silentcallrecorder.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.IBinder

object ShizukuBridgeHelper {

    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val PERMISSION_API_V23 = "moe.shizuku.manager.permission.API_V23"
    const val REQUEST_CODE_SHIZUKU = 9001

    private var shizukuBinder: IBinder? = null

    fun updateBinder(binder: IBinder?) {
        shizukuBinder = binder
    }

    fun isShizukuInstalled(context: Context): Boolean {
        return runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
    }

    fun isBinderAlive(): Boolean {
        return runCatching {
            shizukuBinder?.pingBinder() == true
        }.getOrDefault(false)
    }

    fun hasShizukuPermission(context: Context): Boolean {
        if (!isBinderAlive()) return false
        return runCatching {
            context.checkSelfPermission(PERMISSION_API_V23) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun getStatusSummary(context: Context): String {
        return when {
            !isShizukuInstalled(context) -> "Shizuku: Not Installed (Fallback Active)"
            !isBinderAlive() -> "Shizuku: Service Stopped"
            !hasShizukuPermission(context) -> "Shizuku: Permission Needed"
            else -> "Shizuku: Connected & Ready"
        }
    }
}
