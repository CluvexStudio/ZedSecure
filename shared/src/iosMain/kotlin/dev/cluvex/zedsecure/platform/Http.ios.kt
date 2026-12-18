package dev.cluvex.zedsecure.platform

internal actual fun httpGetText(
    url: String,
    userAgent: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
): String {
    val reply = IosHttp.sendBlocking(IosHttp.request("GET", url, mapOf("User-Agent" to userAgent), null, connectTimeoutMs + readTimeoutMs))
    if (reply.code !in 200..299) throw IllegalStateException("HTTP ${reply.code}")
    return reply.body.decodeToString()
}

internal actual fun httpGetResponse(
    url: String,
    userAgent: String,
    socksPort: Int?,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
): HttpTextResponse {
    val reply = IosHttp.sendBlocking(IosHttp.request("GET", url, mapOf("User-Agent" to userAgent), null, connectTimeoutMs + readTimeoutMs))
    if (reply.code !in 200..299) throw IllegalStateException("HTTP ${reply.code}")
    return HttpTextResponse(reply.code, reply.body.decodeToString(), reply.headers)
}

internal actual suspend fun httpJson(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: String?,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    socksPort: Int?,
): HttpTextResponse {
    val reply = IosHttp.send(IosHttp.request(method, url, headers, body?.encodeToByteArray(), connectTimeoutMs + readTimeoutMs))
    return HttpTextResponse(reply.code, reply.body.decodeToString(), reply.headers)
}

internal actual suspend fun httpPatchJson(
    url: String,
    headers: Map<String, String>,
    body: String,
    connectTimeoutMs: Int,
    readTimeoutMs: Int,
    socksPort: Int?,
): HttpTextResponse {
    val reply = IosHttp.send(IosHttp.request("PATCH", url, headers, body.encodeToByteArray(), connectTimeoutMs + readTimeoutMs))
    return HttpTextResponse(reply.code, reply.body.decodeToString(), emptyMap())
}
