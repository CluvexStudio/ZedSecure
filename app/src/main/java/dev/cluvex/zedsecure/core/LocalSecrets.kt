package dev.cluvex.zedsecure.core

import android.content.Context
import android.content.Intent
import java.security.MessageDigest
import java.security.SecureRandom

object LocalSecrets {
    private const val PREFS = "zed_local_secrets"
    private const val KEY_CONNECT = "connect_token"
    private const val KEY_DEVICE = "device_seed"
    private const val EXTRA_CONNECT_TOKEN = "dev.cluvex.zedsecure.extra.CONNECT_TOKEN"

    private val cache = HashMap<String, String>()

    fun connectIntent(ctx: Context): Intent =
        Intent(ctx, dev.cluvex.zedsecure.MainActivity::class.java).apply {
            action = VpnNotifications.ACTION_CONNECT
            putExtra(EXTRA_CONNECT_TOKEN, secret(ctx, KEY_CONNECT))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

    fun isConnectRequest(ctx: Context, intent: Intent): Boolean {
        val given = runCatching { intent.getStringExtra(EXTRA_CONNECT_TOKEN) }.getOrNull() ?: return false
        return MessageDigest.isEqual(given.toByteArray(), secret(ctx, KEY_CONNECT).toByteArray())
    }

    fun forget(intent: Intent) {
        runCatching { intent.removeExtra(EXTRA_CONNECT_TOKEN) }
    }

    fun openConnectDeviceId(ctx: Context, server: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(secret(ctx, KEY_DEVICE).toByteArray())
        digest.update(0.toByte())
        digest.update(server.trim().lowercase().toByteArray())
        return digest.digest().joinToString("") { "%02X".format(it) }
    }

    @Synchronized
    private fun secret(ctx: Context, key: String): String {
        cache[key]?.let { return it }
        val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val value = prefs.getString(key, null)?.takeIf { it.length == 64 }
            ?: ByteArray(32).also { SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it) }
                .also { prefs.edit().putString(key, it).commit() }
        cache[key] = value
        return value
    }
}
