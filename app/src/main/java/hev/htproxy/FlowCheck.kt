package hev.htproxy

fun interface FlowCheck {
    fun allow(protocol: Int, source: ByteArray, sourcePort: Int, destination: ByteArray, destinationPort: Int): Boolean
}
