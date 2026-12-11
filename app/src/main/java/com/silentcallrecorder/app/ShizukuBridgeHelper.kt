package com.silentcallrecorder.app

import android.content.Context
import android.content.Intent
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

    fun isShizukuServiceRunning(context: Context): Boolean {
        if (!isShizukuInstalled(context)) return false
        if (runCatching { shizukuBinder?.pingBinder() == true }.getOrDefault(false)) {
            return true
        }
        return runCatching {
            val providerUri = android.net.Uri.parse("content://$SHIZUKU_PACKAGE.shizuku")
            val cursor = context.contentResolver.query(providerUri, null, null, null, null)
            cursor?.close()
            cursor != null
        }.getOrDefault(false)
    }

    fun hasShizukuPermission(context: Context): Boolean {
        if (!isShizukuInstalled(context)) return false
        return runCatching {
            context.checkSelfPermission(PERMISSION_API_V23) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun getLaunchIntent(context: Context): Intent? {
        return context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
    }

    fun getStatusSummary(context: Context): String {
        return when {
            !isShizukuInstalled(context) -> "Shizuku: Not Installed (Tap to Setup)"
            !isShizukuServiceRunning(context) -> "Shizuku: Installed - Service Stopped (Tap to Open)"
            !hasShizukuPermission(context) -> "Shizuku: Running - Grant Permission"
            else -> "Shizuku: Connected & Active"
        }
    }
}
