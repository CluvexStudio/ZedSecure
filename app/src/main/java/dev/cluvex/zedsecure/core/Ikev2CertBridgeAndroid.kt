package dev.cluvex.zedsecure.core

import android.app.Activity
import android.os.Build
import android.security.KeyChain
import android.security.keystore.KeyProperties
import dev.cluvex.zedsecure.ui.servers.Ikev2CertBridge
import java.lang.ref.WeakReference
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

object Ikev2CertBridgeAndroid {
    private var activityRef: WeakReference<Activity>? = null

    fun install(activity: Activity) {
        activityRef = WeakReference(activity)
        val app = activity.applicationContext
        Ikev2CertBridge.pickClientCertAlias = { pickClientCertAlias() }
        Ikev2CertBridge.supportsAdvancedIke = { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU }
        Ikev2CertBridge.systemEngineAvailable = { Ikev2Controller.isSupported(app) }
        Ikev2CertBridge.validateProposal = { spec, child ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Ikev2Proposals.isParsable(spec, child)
            } else {
                true
            }
        }
    }

    private suspend fun pickClientCertAlias(): String? {
        val activity = activityRef?.get() ?: return null
        return suspendCancellableCoroutine { cont ->

            KeyChain.choosePrivateKeyAlias(
                activity,
                { alias -> if (cont.isActive) cont.resume(alias) },
                arrayOf(KeyProperties.KEY_ALGORITHM_RSA), null, null, -1, null,
            )
        }
    }
}
