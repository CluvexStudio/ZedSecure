package dev.cluvex.zedsecure.ios

interface IosTextCallback {
    fun done(text: String?)
}

interface IosFileCallback {
    fun done(name: String?, path: String?)
}

interface IosHost {
    fun containerPath(): String

    fun appVersion(): String

    fun startTunnel(request: String)

    fun stopTunnel()

    fun measureOutboundDelay(configJson: String, url: String): Long

    fun coreVersion(): String

    fun cryptoAcceleration(): String

    fun share(text: String)

    fun shareFiles(paths: List<String>)

    fun pickFile(callback: IosFileCallback)

    fun scanQr(callback: IosTextCallback)

    fun pickQrImage(callback: IosTextCallback)

    fun otherVpnActive(): Boolean

    fun toast(message: String)

    fun scannerAvailable(): Boolean

    fun scanStart(config: String): Long

    fun scanError(): String

    fun scanPoll(handle: Long, waitMs: Int): String?

    fun scanStop(handle: Long)

    fun scanFree(handle: Long)

    fun scanCountryGroups(geoip: String, codes: String): String?

    fun aetherAvailable(): Boolean

    fun aetherStart(arguments: String, lines: IosTextCallback): String

    fun aetherPoll(job: Long): String

    fun aetherStop(job: Long)
}
