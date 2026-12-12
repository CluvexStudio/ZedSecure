package dev.cluvex.zedsecure.core

import android.app.AppOpsManager
import android.content.Context
import android.os.Build

object VpnConsent {
    private const val OP_ACTIVATE_VPN = "android:activate_vpn"

    fun granted(context: Context): Boolean = runCatching {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val uid = context.applicationInfo.uid
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ops.unsafeCheckOpNoThrow(OP_ACTIVATE_VPN, uid, context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(OP_ACTIVATE_VPN, uid, context.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)
}
