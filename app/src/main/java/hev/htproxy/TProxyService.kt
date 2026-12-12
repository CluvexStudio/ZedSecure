package hev.htproxy

object TProxyService {
    @Volatile
    var flowCheck: FlowCheck? = null

    @Suppress("FunctionName")
    external fun TProxyStartService(configPath: String, fd: Int): Boolean

    @Suppress("FunctionName")
    external fun TProxyStopService(): Boolean

    @Suppress("FunctionName")
    external fun TProxyIsRunning(): Boolean

    @Suppress("FunctionName")
    external fun TProxyGetStats(): LongArray?

    @JvmStatic
    @Suppress("FunctionName")
    fun TProxyHasFlowCheck(): Boolean = flowCheck != null

    @JvmStatic
    @Suppress("FunctionName")
    fun TProxyAllowFlow(protocol: Int, source: ByteArray, sourcePort: Int, destination: ByteArray, destinationPort: Int): Boolean =
        flowCheck?.allow(protocol, source, sourcePort, destination, destinationPort) ?: true

    init {
        System.loadLibrary("hev-socks5-tunnel")
    }
}
