package dev.cluvex.zedsecure.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Ikev2VpnProfile
import android.net.InetAddresses
import android.net.VpnProfileState
import android.net.ipsec.ike.IkeFqdnIdentification
import android.net.ipsec.ike.IkeIpv4AddrIdentification
import android.net.ipsec.ike.IkeIpv6AddrIdentification
import android.net.ipsec.ike.IkeRfc822AddrIdentification
import android.net.ipsec.ike.IkeSessionParams
import android.net.ipsec.ike.IkeTunnelConnectionParams
import android.net.ipsec.ike.TunnelModeChildSessionParams
import android.os.Build
import android.security.KeyChain
import dev.cluvex.zedsecure.core.AppLog as Log
import androidx.annotation.RequiresApi
import dev.cluvex.zedsecure.R
import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.domain.config.Ikev2Auth
import dev.cluvex.zedsecure.domain.config.Ikev2Profile
import java.io.ByteArrayInputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object Ikev2Controller {
    private const val TAG = "Ikev2Controller"

    private const val CONNECT_TIMEOUT_MS = 45_000L

    private const val POLL_INTERVAL_MS = 750L

    @Volatile
    private var activeRemark: String? = null

    val isActive: Boolean get() = activeRemark != null

    fun isSupported(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_IPSEC_TUNNELS)

    val isSupportedSdk: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    @RequiresApi(Build.VERSION_CODES.R)
    @Throws(Ikev2Exception::class)
    fun provision(context: Context, profile: Ikev2Profile): Intent? {
        check(Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !isMainThread()) {
            "Ikev2Controller.provision must run off the main thread (KeyChain is @WorkerThread)"
        }
        val vpnManager = context.getSystemService(android.net.VpnManager::class.java)
            ?: throw Ikev2Exception(R.string.ikev2_vpn_manager_unavailable)
        val materials = materials(context, profile)
        val secretMissing = when (materials.auth) {
            Ikev2Auth.EAP_MSCHAPV2 -> profile.password.isNotBlank() && profile.plainPassword().isEmpty()
            Ikev2Auth.PSK -> profile.psk.isNotBlank() && profile.plainPsk().isEmpty()
            else -> false
        }
        if (secretMissing) throw Ikev2Exception(R.string.ikev2_secret_unreadable)

        buildAdvanced(profile, materials)?.let { advanced ->
            try {
                return provisionOne(vpnManager, advanced, "advanced")
            } catch (e: SecurityException) {
                throw Ikev2Exception(R.string.ikev2_blocked_by_always_on, e)
            } catch (e: Exception) {
                note("platform refused the advanced profile; falling back to its own proposals", e)
            }
        }

        val simple = buildSimple(profile, materials)
        return try {
            provisionOne(vpnManager, simple, "simple")
        } catch (e: SecurityException) {
            throw Ikev2Exception(R.string.ikev2_blocked_by_always_on, e)
        }
    }

    private fun provisionOne(
        vpnManager: android.net.VpnManager,
        built: Ikev2VpnProfile,
        label: String,
    ): Intent? {
        val consent = vpnManager.provisionVpnProfile(built)
        note("provisioned ($label); consent " + if (consent != null) "required" else "already granted")
        return consent
    }

    internal fun note(message: String, error: Throwable? = null) {
        if (error != null) Log.e(TAG, message, error) else Log.i(TAG, message)
        LogBus.append((if (error != null) "E/IKEv2 " else "I/IKEv2 ") + message +
            (error?.let { ": ${it::class.java.simpleName}: ${it.message}" } ?: ""))
    }

    private fun isMainThread(): Boolean =
        android.os.Looper.myLooper() == android.os.Looper.getMainLooper()

    @RequiresApi(Build.VERSION_CODES.R)
    fun startProvisioned(context: Context, remark: String) {
        val vpnManager = context.getSystemService(android.net.VpnManager::class.java) ?: run {
            VpnManager.onError(context.getString(R.string.ikev2_vpn_manager_unavailable)); return
        }
        activeRemark = remark
        note("starting provisioned session for $remark")
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vpnManager.startProvisionedVpnProfileSession()
            } else {
                @Suppress("DEPRECATION")
                vpnManager.startProvisionedVpnProfile()
            }
        } catch (e: SecurityException) {
            fail(context, context.getString(R.string.ikev2_blocked_by_always_on), e)
            return
        } catch (e: Exception) {
            fail(context, e.message ?: context.getString(R.string.ikev2_failed_generic), e)
            return
        }

        VpnManager.setActiveKind(VpnManager.KIND_IKEV2)
        awaitConnected(context, remark)
    }

    private fun awaitConnected(context: Context, remark: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            awaitOwnVpnNetwork(context, remark)
            return
        }
        val deadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (activeRemark == null) return
            when (currentState(context)) {
                VpnProfileState.STATE_CONNECTED -> {
                    note("platform reports CONNECTED")
                    VpnManager.onConnected(remark).also { startMetrics(context) }
                    return
                }
                VpnProfileState.STATE_FAILED -> {
                    fail(context, context.getString(R.string.ikev2_ike_error), null); return
                }
                VpnProfileState.STATE_DISCONNECTED -> {
                    if (System.currentTimeMillis() > deadline - CONNECT_TIMEOUT_MS + 5_000L) Unit
                }
                else -> Unit
            }
            runCatching { Thread.sleep(POLL_INTERVAL_MS) }.onFailure { return }
        }
        fail(context, context.getString(R.string.ikev2_connect_timeout), null)
    }

    private fun awaitOwnVpnNetwork(context: Context, remark: String) {
        val deadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (activeRemark == null) return
            if (ownVpnNetworkUp(context)) {
                note("platform VPN network is up")
                VpnManager.onConnected(remark).also { startMetrics(context) }
                return
            }
            runCatching { Thread.sleep(POLL_INTERVAL_MS) }.onFailure { return }
        }
        fail(context, context.getString(R.string.ikev2_connect_timeout), null)
    }

    @Suppress("DEPRECATION")
    private fun ownVpnNetworkUp(context: Context): Boolean {
        val connectivity = context.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return runCatching {
            connectivity.allNetworks.any { network ->
                val caps = connectivity.getNetworkCapabilities(network)
                caps != null && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) &&
                    caps.ownerUid == android.os.Process.myUid()
            }
        }.getOrDefault(false)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun currentState(context: Context): Int? = runCatching {
        context.getSystemService(android.net.VpnManager::class.java)
            ?.getProvisionedVpnProfileState()?.state
    }.getOrNull()

    private fun fail(context: Context, reason: String, cause: Throwable?) {
        note("failed: $reason", cause)
        stopMetrics(context)
        activeRemark = null
        runCatching {
            context.getSystemService(android.net.VpnManager::class.java)?.stopProvisionedVpnProfile()
        }
        forgetProvisionedProfile(context)
        VpnManager.onError(reason)
    }

    private fun startMetrics(context: Context) {
        if (metricsJob?.isActive == true) return
        val app = context.applicationContext
        notifyContext = app
        val startedAt = System.currentTimeMillis()
        var lastRx = android.net.TrafficStats.getTotalRxBytes()
        var lastTx = android.net.TrafficStats.getTotalTxBytes()
        var lastAt = android.os.SystemClock.elapsedRealtime()
        var totalDown = 0L
        var totalUp = 0L
        val power = app.getSystemService(android.os.PowerManager::class.java)
        synchronized(notifyLock) { notifying = true }
        showNotification(app, startedAt, 0, 0, 0, 0, force = true)
        metricsJob = metricsScope.launch {
            var waitMs = dev.cluvex.zedsecure.domain.power.PowerPolicy.cadence(screenOn = true).tickMs
            var wasAwake = true
            while (isActive) {
                delay(waitMs)
                if (activeRemark == null) break
                val awake = runCatching { power?.isInteractive }.getOrNull() ?: true
                waitMs = dev.cluvex.zedsecure.domain.power.PowerPolicy.cadence(screenOn = awake).tickMs
                val rx = android.net.TrafficStats.getTotalRxBytes()
                val tx = android.net.TrafficStats.getTotalTxBytes()

                val down = if (rx >= 0 && lastRx >= 0 && rx >= lastRx) rx - lastRx else 0L
                val up = if (tx >= 0 && lastTx >= 0 && tx >= lastTx) tx - lastTx else 0L
                lastRx = rx
                lastTx = tx
                totalDown += down
                totalUp += up
                val now = android.os.SystemClock.elapsedRealtime()
                val spanMs = (now - lastAt).coerceAtLeast(1L)
                lastAt = now
                val downBps = down * 1000L / spanMs
                val upBps = up * 1000L / spanMs
                VpnManager.onMetrics(
                    ((System.currentTimeMillis() - startedAt) / 1000).toInt(),
                    downBps, upBps, totalDown, totalUp,
                )
                if (awake) showNotification(app, startedAt, downBps, upBps, totalDown, totalUp, force = !wasAwake)
                wasAwake = awake
            }
        }
    }

    private fun stopMetrics(context: Context? = null) {
        metricsJob?.cancel()
        metricsJob = null
        synchronized(notifyLock) {
            notifying = false
            shownKey = null
            (context?.applicationContext ?: notifyContext)?.let { ctx ->
                runCatching {
                    ctx.getSystemService(android.app.NotificationManager::class.java)
                        ?.cancel(VpnNotifications.IKEV2_NOTIFICATION_ID)
                }
            }
        }
    }

    private val notifyLock = Any()
    @Volatile private var notifying = false
    private var shownKey: String? = null
    private var notifyContext: Context? = null

    private fun showNotification(
        context: Context,
        connectedAt: Long,
        downBps: Long,
        upBps: Long,
        totalDown: Long,
        totalUp: Long,
        force: Boolean,
    ) {
        val remark = activeRemark ?: return
        val settings = runCatching {
            (context as dev.cluvex.zedsecure.ZedSecureApp).container.settingsRepository.settings.value
        }.getOrNull() ?: dev.cluvex.zedsecure.domain.model.AppSettings()
        val showSpeed = settings.speedInNotification
        val bentoCard = !settings.liveNotification && settings.notifStyle == dev.cluvex.zedsecure.domain.model.NotifStyle.Bento
        val live = if (showSpeed) {
            listOf(
                dev.cluvex.zedsecure.ui.format.formatRate(downBps), dev.cluvex.zedsecure.ui.format.formatRate(upBps),
                dev.cluvex.zedsecure.ui.format.formatBytes(totalDown), dev.cluvex.zedsecure.ui.format.formatBytes(totalUp),
                (System.currentTimeMillis() - connectedAt) / 60_000L,
            ).joinToString("|")
        } else ""
        val key = listOf(remark, live, showSpeed, settings.liveNotification, settings.notifChip, settings.notifStyle).joinToString("|")
        synchronized(notifyLock) {
            if (!notifying) return
            if (!force && key == shownKey) return
            shownKey = key
            runCatching {
                val notifications = VpnNotifications(context)
                notifications.createChannel()
                val notification = notifications.build(
                    server = remark,
                    phase = VpnNotifications.Phase.Connected,
                    protocolLabel = "IKEv2",
                    downBps = downBps,
                    upBps = upBps,
                    totalDown = totalDown,
                    totalUp = totalUp,
                    connectedAt = connectedAt,
                    showSpeed = showSpeed,
                    livePromotion = settings.liveNotification,
                    chip = settings.notifChip,
                    bentoCard = bentoCard,
                    stop = Ikev2StopReceiver.pendingIntent(context),
                )
                context.getSystemService(android.app.NotificationManager::class.java)
                    ?.notify(VpnNotifications.IKEV2_NOTIFICATION_ID, notification)
            }.onFailure { Log.w(TAG, "could not show the IKEv2 notification", it) }
        }
    }

    private val metricsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var metricsJob: Job? = null

    fun stop(context: Context) {
        stopMetrics(context)
        activeRemark = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                context.getSystemService(android.net.VpnManager::class.java)?.stopProvisionedVpnProfile()
            }
            forgetProvisionedProfile(context)
        }
        VpnManager.onDisconnected()
    }

    fun forgetProvisionedProfile(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            context.getSystemService(android.net.VpnManager::class.java)?.deleteProvisionedVpnProfile()
        }.onFailure { Log.w(TAG, "deleteProvisionedVpnProfile failed", it) }
    }

    fun onPlatformEvent(context: Context, state: Int?, reason: String?) {
        val remark = activeRemark ?: run {
            if (reason != null || state == VpnProfileState.STATE_DISCONNECTED) cancelNotification(context)
            return
        }
        when {
            reason != null -> fail(context, reason, null)
            state == VpnProfileState.STATE_CONNECTED -> VpnManager.onConnected(remark).also { startMetrics(context) }
            state == VpnProfileState.STATE_DISCONNECTED -> { stopMetrics(context); activeRemark = null; VpnManager.onDisconnected() }
        }
    }

    fun stopOrphan(context: Context) {
        note("stopping a session this process did not start")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                context.getSystemService(android.net.VpnManager::class.java)?.stopProvisionedVpnProfile()
            }
            forgetProvisionedProfile(context)
        }
        cancelNotification(context)
    }

    fun reconcileAtLaunch(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val up = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) resync(context) else ownVpnNetworkUp(context)
        if (!up) cancelNotification(context)
    }

    fun cancelNotification(context: Context) {
        runCatching {
            context.getSystemService(android.app.NotificationManager::class.java)
                ?.cancel(VpnNotifications.IKEV2_NOTIFICATION_ID)
        }
    }

    fun resync(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return isActive
        val state = currentState(context) ?: return isActive
        val up = state == VpnProfileState.STATE_CONNECTED || state == VpnProfileState.STATE_CONNECTING
        if (up && activeRemark == null) {
            activeRemark = context.getString(R.string.ikev2_adopted_session)
            if (state == VpnProfileState.STATE_CONNECTED) VpnManager.onConnected(activeRemark).also { startMetrics(context) }
            else VpnManager.onStarting(activeRemark!!)
        } else if (!up && activeRemark != null) {
            stopMetrics(context)
            activeRemark = null
            VpnManager.onDisconnected()
        }
        return up
    }

    private class Materials(
        val auth: Ikev2Auth,
        val serverCa: X509Certificate?,
        val cert: Pair<X509Certificate, PrivateKey>?,
    )

    @RequiresApi(Build.VERSION_CODES.R)
    private fun materials(context: Context, profile: Ikev2Profile): Materials {
        val auth = profile.effectiveAuth
        return Materials(
            auth = auth,
            serverCa = parseCa(profile.caCertPem),

            cert = if (auth == Ikev2Auth.CERTIFICATE || auth == Ikev2Auth.EAP_TLS) {
                loadClientCert(context, profile)
            } else null,
        )
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun buildAdvanced(profile: Ikev2Profile, m: Materials): Ikev2VpnProfile? {
        val wanted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            m.auth != Ikev2Auth.EAP_MSCHAPV2 &&
            (profile.remoteId.isNotBlank() || profile.ikeProposal.isNotBlank() ||
                profile.espProposal.isNotBlank())
        if (!wanted) return null
        return buildViaIkeParams(profile, m.auth, m.cert, m.serverCa)
            ?: null.also { Log.w(TAG, "advanced IKE parameters were not usable") }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun buildSimple(profile: Ikev2Profile, m: Materials): Ikev2VpnProfile {
        val auth = m.auth
        val cert = m.cert
        val serverCa = m.serverCa
        val identity = localIdentity(profile, cert?.first)

        Log.i(TAG, "IKEv2 simple params: identity=$identity mtu=${profile.mtu} (platform adds mobike)")
        val builder = Ikev2VpnProfile.Builder(profile.server, identity)
        tune(builder, profile)
        applyAuth(builder, profile, auth, cert, serverCa)
        return builder.build()
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun buildViaIkeParams(
        profile: Ikev2Profile,
        auth: Ikev2Auth,
        cert: Pair<X509Certificate, PrivateKey>?,
        serverCa: X509Certificate?,
    ): Ikev2VpnProfile? = runCatching {
        val ike = IkeSessionParams.Builder()
            .setServerHostname(profile.server)
            .setLocalIdentification(ikeIdentification(localIdentity(profile, cert?.first)))
            .setRemoteIdentification(ikeIdentification(profile.effectiveRemoteId))

            .addIkeOption(IkeSessionParams.IKE_OPTION_MOBIKE)
        if (profile.remoteId.isBlank()) ike.addIkeOption(IkeSessionParams.IKE_OPTION_ACCEPT_ANY_REMOTE_ID)
        when (auth) {
            Ikev2Auth.PSK -> ike.setAuthPsk(profile.plainPsk().toByteArray())
            Ikev2Auth.CERTIFICATE, Ikev2Auth.EAP_TLS -> {
                val (chainCert, key) = cert ?: return@runCatching null
                ike.setAuthDigitalSignature(serverCa, chainCert, key)
            }

            Ikev2Auth.EAP_MSCHAPV2 -> return@runCatching null
        }

        ike.addIkeSaProposal(Ikev2Proposals.parseIke(profile.ikeProposal) ?: Ikev2Proposals.defaultIke())

        val child = TunnelModeChildSessionParams.Builder()
        child.addChildSaProposal(
            Ikev2Proposals.parseChild(profile.espProposal) ?: Ikev2Proposals.defaultChild(),
        )
        child.addInternalAddressRequest(android.system.OsConstants.AF_INET)
            .addInternalAddressRequest(android.system.OsConstants.AF_INET6)
            .addInternalDnsServerRequest(android.system.OsConstants.AF_INET)
            .addInternalDnsServerRequest(android.system.OsConstants.AF_INET6)

        Log.i(TAG, "IKEv2 advanced params: mobike=on remoteId=${profile.effectiveRemoteId} mtu=${profile.mtu}")
        Ikev2VpnProfile.Builder(IkeTunnelConnectionParams(ike.build(), child.build()))
            .also { tune(it, profile) }
            .build()
    }.onFailure { Log.w(TAG, "IkeTunnelConnectionParams build failed", it) }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.R)
    private fun tune(builder: Ikev2VpnProfile.Builder, profile: Ikev2Profile) {
        builder.setMaxMtu(profile.mtu.coerceIn(1280, 1500))

        builder.setMetered(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            builder.setRequiresInternetValidation(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            builder.setAutomaticNattKeepaliveTimerEnabled(true)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun applyAuth(
        builder: Ikev2VpnProfile.Builder,
        profile: Ikev2Profile,
        auth: Ikev2Auth,
        cert: Pair<X509Certificate, PrivateKey>?,
        serverCa: X509Certificate?,
    ) {
        when (auth) {
            Ikev2Auth.EAP_MSCHAPV2 ->
                builder.setAuthUsernamePassword(profile.username, profile.plainPassword(), serverCa)
            Ikev2Auth.CERTIFICATE, Ikev2Auth.EAP_TLS -> {
                val (chainCert, key) = cert ?: throw Ikev2Exception(R.string.ikev2_cert_unavailable)
                builder.setAuthDigitalSignature(chainCert, key, serverCa)
            }
            Ikev2Auth.PSK -> builder.setAuthPsk(profile.plainPsk().toByteArray())
        }
    }

    private fun loadClientCert(context: Context, profile: Ikev2Profile): Pair<X509Certificate, PrivateKey> {
        val chain = try {
            KeyChain.getCertificateChain(context, profile.userCertAlias)
        } catch (e: Exception) {
            throw Ikev2Exception(R.string.ikev2_cert_unavailable, e)
        }
        val key = try {
            KeyChain.getPrivateKey(context, profile.userCertAlias)
        } catch (e: Exception) {
            throw Ikev2Exception(R.string.ikev2_cert_unavailable, e)
        }
        if (chain.isNullOrEmpty() || key == null) throw Ikev2Exception(R.string.ikev2_cert_unavailable)

        if (key !is RSAPrivateKey || key.encoded == null) {
            throw Ikev2Exception(R.string.ikev2_cert_not_exportable)
        }
        return (chain.first() as X509Certificate) to key
    }

    internal fun localIdentity(profile: Ikev2Profile, cert: X509Certificate?): String {
        profile.localId.takeIf { it.isNotBlank() }?.let { return it }
        cert?.let { certIdentity(it)?.let { san -> return san } }
        return profile.username.ifBlank { profile.server }
    }

    internal fun certIdentity(cert: X509Certificate): String? {
        val sans = runCatching { cert.subjectAlternativeNames }.getOrNull()
        sans?.forEach { entry ->
            val type = entry.getOrNull(0) as? Int ?: return@forEach
            val value = entry.getOrNull(1) as? String ?: return@forEach
            when (type) {
                2 -> return "@$value"
                1 -> return "@@$value"
                7 -> return value
            }
        }
        val dn = runCatching { cert.subjectX500Principal.name }.getOrNull() ?: return null
        val cn = Regex("CN=([^,]+)").find(dn)?.groupValues?.getOrNull(1)?.trim()
        return cn?.takeIf { it.isNotBlank() }?.let { if (it.contains('@')) "@@$it" else "@$it" }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun ikeIdentification(value: String): android.net.ipsec.ike.IkeIdentification =
        when (val id = identityKind(value)) {
            is IdentityKind.Email -> IkeRfc822AddrIdentification(id.value)
            is IdentityKind.Fqdn -> IkeFqdnIdentification(id.value)
            is IdentityKind.Address -> {
                val addr = id.value.takeIf(InetAddresses::isNumericAddress)?.let(InetAddresses::parseNumericAddress)
                when (addr) {
                    is Inet4Address -> IkeIpv4AddrIdentification(addr)
                    is Inet6Address -> IkeIpv6AddrIdentification(addr)
                    else -> IkeFqdnIdentification(id.value)
                }
            }
        }

    internal sealed class IdentityKind(val value: String) {
        class Email(value: String) : IdentityKind(value)
        class Fqdn(value: String) : IdentityKind(value)
        class Address(value: String) : IdentityKind(value)
    }

    internal fun identityKind(value: String): IdentityKind = when {
        value.startsWith("@@") -> IdentityKind.Email(value.removePrefix("@@"))
        value.startsWith("@") -> IdentityKind.Fqdn(value.removePrefix("@"))
        '@' in value -> IdentityKind.Email(value)
        IP_LITERAL.matches(value) -> IdentityKind.Address(value)
        else -> IdentityKind.Fqdn(value)
    }

    private val IP_LITERAL = Regex("""^(\d{1,3}(\.\d{1,3}){3}|[0-9A-Fa-f]*:[0-9A-Fa-f:.]*)$""")

    private fun parseCa(pem: String): X509Certificate? {
        if (pem.isBlank()) return null
        return runCatching {
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(pem.toByteArray())) as X509Certificate
        }.getOrElse { throw Ikev2Exception(R.string.ikev2_ca_invalid, it) }
    }
}

class Ikev2Exception(
    val messageRes: Int,
    cause: Throwable? = null,
) : Exception(cause?.message, cause)
