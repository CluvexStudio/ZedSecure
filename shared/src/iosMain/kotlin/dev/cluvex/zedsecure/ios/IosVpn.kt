package dev.cluvex.zedsecure.ios

import dev.cluvex.zedsecure.core.LogBus
import dev.cluvex.zedsecure.core.VpnManager
import dev.cluvex.zedsecure.crypto.ZsxExpiredException
import dev.cluvex.zedsecure.crypto.ZsxLegacyException
import dev.cluvex.zedsecure.data.config.CrossChainUdpUnsupportedException
import dev.cluvex.zedsecure.data.config.CrossChainUnsupportedException
import dev.cluvex.zedsecure.data.config.ProxyChainMemberMissingException
import dev.cluvex.zedsecure.domain.config.AutoSelectNoMembersException
import dev.cluvex.zedsecure.domain.config.ServerlessHopException
import dev.cluvex.zedsecure.domain.config.UdpHopUnsupportedException
import dev.cluvex.zedsecure.domain.config.UnsupportedTransportException
import dev.cluvex.zedsecure.domain.model.ConnectionState
import dev.cluvex.zedsecure.platform.currentTimeMillis
import dev.cluvex.zedsecure.shared.resources.Res
import dev.cluvex.zedsecure.shared.resources.auto_all_excluded
import dev.cluvex.zedsecure.shared.resources.auto_no_members
import dev.cluvex.zedsecure.shared.resources.chain_member_missing
import dev.cluvex.zedsecure.shared.resources.chain_serverless_no_direct
import dev.cluvex.zedsecure.shared.resources.chain_serverless_no_server
import dev.cluvex.zedsecure.shared.resources.chain_serverless_not_first
import dev.cluvex.zedsecure.shared.resources.chain_udp_hop_unsupported
import dev.cluvex.zedsecure.shared.resources.config_invalid
import dev.cluvex.zedsecure.shared.resources.crosschain_bad_carrier
import dev.cluvex.zedsecure.shared.resources.crosschain_bad_dialer
import dev.cluvex.zedsecure.shared.resources.crosschain_udp_unsupported
import dev.cluvex.zedsecure.shared.resources.select_config_first
import dev.cluvex.zedsecure.shared.resources.transport_unsupported
import dev.cluvex.zedsecure.shared.resources.zsx_expired
import dev.cluvex.zedsecure.shared.resources.zsx_legacy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.getString

object IosVpn {
    const val STATUS_INVALID = 0
    const val STATUS_DISCONNECTED = 1
    const val STATUS_CONNECTING = 2
    const val STATUS_CONNECTED = 3
    const val STATUS_REASSERTING = 4
    const val STATUS_DISCONNECTING = 5

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { encodeDefaults = true }

    private var remark = ""
    private var connectedAt = 0L
    private var lastUp = -1L
    private var lastDown = -1L
    private var lastAt = 0L

    fun toggle() {
        val state = VpnManager.status.value.state
        if (state.isActive || state.isTransitioning) {
            stop()
            return
        }
        start()
    }

    fun start() {
        val chosen = IosApp.configRepository.activeProfile()
        if (chosen == null) {
            scope.launch { VpnManager.onError(getString(Res.string.select_config_first)) }
            return
        }
        VpnManager.onStarting(chosen.name)
        scope.launch {
            val request = try {
                IosPlanner.plan(chosen, IosApp.configRepository, IosApp.settings.settings.value)
            } catch (e: Exception) {
                VpnManager.onError(messageFor(e))
                return@launch
            }
            remark = request.remark
            lastUp = -1L
            lastDown = -1L
            VpnManager.setActiveKind(request.kind)
            withContext(Dispatchers.Main) { IosApp.host.startTunnel(json.encodeToString(TunnelRequest.serializer(), request)) }
        }
    }

    fun stop() {
        if (!VpnManager.onStopping()) return
        scope.launch(Dispatchers.Main) { IosApp.host.stopTunnel() }
    }

    fun reconnectIfRunning() {
        val state = VpnManager.status.value.state
        if (state != ConnectionState.Connected && state != ConnectionState.Connecting) return
        scope.launch {
            stop()
            withTimeoutOrNull(15_000) { VpnManager.status.first { it.state == ConnectionState.Idle } } ?: return@launch
            start()
        }
    }

    fun onStatus(status: Int, message: String?) {
        when (status) {
            STATUS_CONNECTING -> if (!VpnManager.status.value.state.isActive) VpnManager.onStarting(remark.ifEmpty { "ZedSecure" })
            STATUS_CONNECTED -> {
                if (VpnManager.status.value.state != ConnectionState.Connected) {
                    connectedAt = currentTimeMillis()
                    VpnManager.onConnected(remark.ifEmpty { null })
                }
            }
            STATUS_REASSERTING -> Unit
            STATUS_DISCONNECTING -> VpnManager.onStopping()
            STATUS_DISCONNECTED, STATUS_INVALID -> {
                if (!message.isNullOrBlank() && VpnManager.status.value.state != ConnectionState.Disconnecting) {
                    LogBus.append("E/Tunnel $message")
                    VpnManager.onError(message)
                    VpnManager.onDisconnected(keepError = true)
                } else {
                    VpnManager.onDisconnected()
                }
            }
        }
    }

    fun onStats(totalUp: Long, totalDown: Long) {
        val now = currentTimeMillis()
        if (lastUp >= 0 && lastDown >= 0 && now > lastAt) {
            val seconds = (now - lastAt) / 1000.0
            val upBps = ((totalUp - lastUp).coerceAtLeast(0) / seconds).toLong()
            val downBps = ((totalDown - lastDown).coerceAtLeast(0) / seconds).toLong()
            val duration = ((now - connectedAt) / 1000).toInt().coerceAtLeast(0)
            VpnManager.onMetrics(duration, downBps, upBps, totalDown, totalUp)
        }
        lastUp = totalUp
        lastDown = totalDown
        lastAt = now
    }

    private suspend fun messageFor(e: Exception): String = when (e) {
        is UnsupportedTransportException -> getString(Res.string.transport_unsupported, e.transport)
        is ZsxLegacyException -> getString(Res.string.zsx_legacy)
        is ZsxExpiredException -> getString(Res.string.zsx_expired)
        is ProxyChainMemberMissingException -> getString(Res.string.chain_member_missing, e.missing.joinToString(", "))
        is CrossChainUnsupportedException -> getString(
            if (e.reason == CrossChainUnsupportedException.CARRIER) Res.string.crosschain_bad_carrier else Res.string.crosschain_bad_dialer,
            e.engine,
        )
        is CrossChainUdpUnsupportedException -> getString(Res.string.crosschain_udp_unsupported, e.protocol, e.carrier)
        is UdpHopUnsupportedException -> getString(Res.string.chain_udp_hop_unsupported, e.member, e.previous)
        is ServerlessHopException -> getString(
            when (e.reason) {
                ServerlessHopException.Reason.NotFirst -> Res.string.chain_serverless_not_first
                ServerlessHopException.Reason.NoServer -> Res.string.chain_serverless_no_server
                ServerlessHopException.Reason.NoDirectOutbound -> Res.string.chain_serverless_no_direct
            },
        )
        is AutoSelectNoMembersException -> getString(if (e.excluded > 0) Res.string.auto_all_excluded else Res.string.auto_no_members)
        is UnsupportedOnIosException -> e.message.orEmpty()
        else -> e.message?.takeIf { it.isNotBlank() } ?: getString(Res.string.config_invalid)
    }
}
