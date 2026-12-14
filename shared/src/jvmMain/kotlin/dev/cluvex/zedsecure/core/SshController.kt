package dev.cluvex.zedsecure.core

import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import dev.cluvex.zedsecure.domain.config.SshProfile
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean

class SshController(
    private val profile: SshProfile,
    private val cipher: String,
    private val compression: Boolean,
    private val listenPort: Int,

    private val maxListenPort: Int = listenPort + 9,
    private val listenHost: String = "127.0.0.1",

    private val proxySocksHost: String? = null,
    private val proxySocksPort: Int = 0,
    private val proxySocksUser: String = "",
    private val proxySocksPass: String = "",

    through: String = "",
) {
    private val place = SshHostKeys.placeOf(profile.host, profile.port, through)
    private val pinned = profile.hostKey.isNotBlank()
    private val pins = SshHostKeys.pinsOf(profile.hostKey)

    private var session: Session? = null
    private var server: ServerSocket? = null
    private val running = AtomicBoolean(false)

    val isRunning: Boolean get() = running.get() && session?.isConnected == true

    @Volatile var lastError: String? = null

    fun start(): Int {
        lastError = null
        return try {
            JSch.setConfig("CheckKexes", "")
            JSch.setConfig("kex", KEX_ORDER)
            session = connect()

            var bound: ServerSocket? = null
            var boundPort = -1
            for (candidate in listenPort..maxListenPort) {
                val attempt = ServerSocket()
                attempt.reuseAddress = true
                try {
                    attempt.bind(InetSocketAddress(listenHost, candidate))
                    bound = attempt
                    boundPort = candidate
                    break
                } catch (_: Exception) {
                    runCatching { attempt.close() }
                }
            }
            val srv = bound ?: throw IllegalStateException(
                "no free local port in $listenPort..$maxListenPort for the SSH SOCKS server",
            )
            server = srv
            running.set(true)
            Thread({ acceptLoop(srv) }, "ssh-socks-accept").apply { isDaemon = true }.start()
            LogBus.append("I/$TAG SSH connected to ${profile.host}:${profile.port}, SOCKS on $listenHost:$boundPort")
            boundPort
        } catch (e: Exception) {
            lastError = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            LogBus.append("E/$TAG SSH failed to start: $lastError")
            stop()
            -1
        }
    }

    private fun connect(): Session {
        val refusedTypes = LinkedHashSet<String>()
        var offered = ""
        while (true) {
            val guard = ServerKeyGuard()
            try {
                return open(guard, refusedTypes)
            } catch (e: Exception) {
                val refused = guard.refused
                if (refused == null && refusedTypes.isEmpty()) throw e
                if (refused != null) offered = "${refused.type} ${refused.fingerprint}"
                if (refused != null && pinned && refusedTypes.add(refused.type)) continue
                val problem = if (pinned) ConnectionFault.SERVER_KEY_MISMATCH else ConnectionFault.SERVER_KEY_CHANGED
                throw IllegalStateException("$problem: $place shows $offered", e)
            }
        }
    }

    private fun open(guard: ServerKeyGuard, refusedTypes: Set<String>): Session {
        val jsch = JSch()
        if (profile.authType == SshProfile.AUTH_KEY && profile.privateKey.isNotBlank()) {
            jsch.addIdentity(
                "zed", profile.privateKey.toByteArray(), null,
                profile.keyPassphrase.takeIf { it.isNotBlank() }?.toByteArray(),
            )
        }
        val s = jsch.getSession(profile.username, profile.host, profile.port)
        s.hostKeyRepository = guard
        if (proxySocksHost != null && proxySocksPort > 0) {
            val proxy = com.jcraft.jsch.ProxySOCKS5(proxySocksHost, proxySocksPort)
            if (proxySocksUser.isNotBlank()) proxy.setUserPasswd(proxySocksUser, proxySocksPass)
            s.setProxy(proxy)
        }
        s.setConfig(sessionProps())
        if (refusedTypes.isNotEmpty()) s.setConfig("server_host_key", keyAlgorithmsExcept(refusedTypes))
        if (profile.authType == SshProfile.AUTH_KEY) {
            s.setConfig("PreferredAuthentications", "publickey")
        } else {
            s.setPassword(profile.password)
            s.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        }
        s.connect(CONNECT_TIMEOUT_MS)
        return s
    }

    private fun keyAlgorithmsExcept(types: Set<String>): String {
        val left = JSch.getConfig("server_host_key").split(',').map { it.trim() }.filter { algorithm ->
            algorithm.isNotEmpty() && (if (algorithm.startsWith("rsa-sha2-")) "ssh-rsa" else algorithm) !in types
        }
        check(left.isNotEmpty()) { "the server has no other key to check" }
        return left.joinToString(",")
    }

    private inner class ServerKeyGuard : HostKeyRepository {
        @Volatile var refused: SshHostKeys.Key? = null
            private set

        override fun check(host: String?, key: ByteArray): Int {
            val offered = SshHostKeys.keyOf(key)
            val known = SshHostKeys.trusted.value[place].orEmpty()
            val accepted = when {
                pinned -> offered.fingerprint in pins
                known.isEmpty() -> {
                    SshHostKeys.trust(place, offered)
                    LogBus.append("I/$TAG saved the key of $place on the first connection: ${offered.type} ${offered.fingerprint}")
                    true
                }
                else -> known.any { it.fingerprint == offered.fingerprint }
            }
            if (accepted) return HostKeyRepository.OK
            refused = offered
            if (!pinned) SshHostKeys.refuse(place, offered)
            return HostKeyRepository.CHANGED
        }

        override fun getHostKey(host: String?, type: String?): Array<HostKey> {
            if (pinned) return emptyArray()
            return SshHostKeys.trusted.value[place].orEmpty()
                .filter { type == null || it.type == type }
                .mapNotNull { key -> KEY_TYPES[key.type]?.let { HostKey(host ?: place, it, ByteArray(0)) } }
                .toTypedArray()
        }

        override fun getHostKey(): Array<HostKey> = getHostKey(null, null)

        override fun getKnownHostsRepositoryID(): String = "ZedSecure"

        override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit

        override fun remove(host: String?, type: String?) = Unit

        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
    }

    fun stop() {
        running.set(false)
        runCatching { server?.close() }
        server = null
        runCatching { session?.disconnect() }
        session = null
    }

    private fun acceptLoop(listener: ServerSocket) {
        var failures = 0
        while (running.get()) {
            val client = try {
                listener.accept().also { failures = 0 }
            } catch (e: Exception) {
                if (!running.get() || listener.isClosed) return
                if (++failures >= MAX_ACCEPT_FAILURES) {
                    lastError = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    LogBus.append("E/$TAG the local SOCKS server stopped taking connections: $lastError")
                    stop()
                    return
                }
                Thread.sleep(minOf(1_000L, 20L shl failures))
                continue
            }
            Thread({ serveClient(client) }, "ssh-socks").apply { isDaemon = true }.start()
        }
    }

    private class Target(val host: String, val port: Int)

    private class Tunnel(val channel: ChannelDirectTCPIP, val input: InputStream, val output: OutputStream)

    private fun serveClient(client: Socket) {
        try {
            client.use { socket ->
                socket.tcpNoDelay = true
                val fromClient = socket.getInputStream()
                val toClient = socket.getOutputStream()
                val target = readConnectRequest(fromClient, toClient) ?: return
                val tunnel = openTunnel(target) ?: run {
                    toClient.socksReply(REPLY_REFUSED)
                    return
                }
                toClient.socksReply(REPLY_SUCCEEDED)
                splice(fromClient, toClient, tunnel)
            }
        } catch (e: Exception) {
            if (running.get()) LogBus.append("D/$TAG SOCKS client ended: ${e.message}")
        }
    }

    private fun readConnectRequest(input: InputStream, output: OutputStream): Target? {
        if (input.read() != SOCKS_VERSION) return null
        val methodCount = input.read()
        if (methodCount < 0) return null
        input.readBytes(methodCount)
        output.sendAll(byteArrayOf(SOCKS_VERSION.toByte(), METHOD_NO_AUTH.toByte()))

        if (input.read() != SOCKS_VERSION) return null
        val command = input.read()
        input.read()
        val host = when (input.read()) {
            ADDR_IPV4 -> InetAddress.getByAddress(input.readBytes(4)).hostAddress
            ADDR_IPV6 -> InetAddress.getByAddress(input.readBytes(16)).hostAddress
            ADDR_DOMAIN -> {
                val length = input.read()
                if (length <= 0) return null
                String(input.readBytes(length), Charsets.US_ASCII)
            }
            else -> {
                output.socksReply(REPLY_ADDRESS_TYPE_UNSUPPORTED)
                return null
            }
        }
        val portBytes = input.readBytes(2)
        val port = ((portBytes[0].toInt() and 0xFF) shl 8) or (portBytes[1].toInt() and 0xFF)
        if (command != CMD_CONNECT) {
            output.socksReply(REPLY_COMMAND_UNSUPPORTED)
            return null
        }
        return Target(host, port)
    }

    private fun openTunnel(target: Target): Tunnel? {
        val ssh = session ?: return null
        val channel = runCatching { ssh.openChannel("direct-tcpip") as ChannelDirectTCPIP }.getOrNull()
            ?: return null
        channel.setHost(target.host)
        channel.setPort(target.port)

        val input = channel.inputStream
        val output = channel.outputStream
        return try {
            channel.connect(CONNECT_TIMEOUT_MS)
            Tunnel(channel, input, output)
        } catch (e: Exception) {
            runCatching { channel.disconnect() }
            null
        }
    }

    private fun splice(fromClient: InputStream, toClient: OutputStream, tunnel: Tunnel) {
        val upstream = Thread({
            runCatching { fromClient.pumpInto(tunnel.output) }
            runCatching { tunnel.output.close() }
        }, "ssh-socks-up").apply { isDaemon = true; start() }
        runCatching { tunnel.input.pumpInto(toClient) }
        runCatching { tunnel.channel.disconnect() }
        upstream.interrupt()
    }

    private fun sessionProps(): Properties = Properties().apply {
        put("StrictHostKeyChecking", "yes")
        put("prefer_known_host_key_types", "yes")
        if (cipher != "auto" && cipher.isNotBlank()) {
            put("cipher.s2c", cipher); put("cipher.c2s", cipher)
        } else {
            put("cipher.s2c", AUTO_CIPHER_ORDER); put("cipher.c2s", AUTO_CIPHER_ORDER)
        }
        if (compression) {
            put("compression.s2c", "zlib@openssh.com,zlib,none")
            put("compression.c2s", "zlib@openssh.com,zlib,none")
        } else {
            put("compression.s2c", "none"); put("compression.c2s", "none")
        }
    }

    private fun InputStream.readBytes(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var filled = 0
        while (filled < count) {
            val read = read(bytes, filled, count - filled)
            if (read < 0) throw EOFException()
            filled += read
        }
        return bytes
    }

    private fun InputStream.pumpInto(sink: OutputStream) {
        val buffer = ByteArray(PUMP_BUFFER)
        while (true) {
            val read = read(buffer)
            if (read < 0) return
            sink.write(buffer, 0, read)
            sink.flush()
        }
    }

    private fun OutputStream.sendAll(bytes: ByteArray) {
        write(bytes)
        flush()
    }

    private fun OutputStream.socksReply(status: Int) {
        val reply = ByteArray(10)
        reply[0] = SOCKS_VERSION.toByte()
        reply[1] = status.toByte()
        reply[3] = ADDR_IPV4.toByte()
        sendAll(reply)
    }

    private companion object {
        const val TAG = "Ssh"
        const val CONNECT_TIMEOUT_MS = 30_000
        const val PUMP_BUFFER = 16384
        const val MAX_ACCEPT_FAILURES = 20

        const val SOCKS_VERSION = 0x05
        const val METHOD_NO_AUTH = 0x00
        const val CMD_CONNECT = 0x01
        const val ADDR_IPV4 = 0x01
        const val ADDR_DOMAIN = 0x03
        const val ADDR_IPV6 = 0x04
        const val REPLY_SUCCEEDED = 0x00
        const val REPLY_REFUSED = 0x05
        const val REPLY_COMMAND_UNSUPPORTED = 0x07
        const val REPLY_ADDRESS_TYPE_UNSUPPORTED = 0x08
        const val AUTO_CIPHER_ORDER =
            "aes128-gcm@openssh.com,chacha20-poly1305@openssh.com,aes256-gcm@openssh.com,aes128-ctr,aes256-ctr"
        const val KEX_ORDER =
            "curve25519-sha256,curve25519-sha256@libssh.org,ecdh-sha2-nistp256,ecdh-sha2-nistp384," +
                "ecdh-sha2-nistp521,diffie-hellman-group-exchange-sha256,diffie-hellman-group16-sha512," +
                "diffie-hellman-group18-sha512,diffie-hellman-group14-sha256"
        val KEY_TYPES = mapOf(
            "ssh-rsa" to HostKey.SSHRSA,
            "ecdsa-sha2-nistp256" to HostKey.ECDSA256,
            "ecdsa-sha2-nistp384" to HostKey.ECDSA384,
            "ecdsa-sha2-nistp521" to HostKey.ECDSA521,
            "ssh-ed25519" to HostKey.ED25519,
            "ssh-ed448" to HostKey.ED448,
        )
    }
}
