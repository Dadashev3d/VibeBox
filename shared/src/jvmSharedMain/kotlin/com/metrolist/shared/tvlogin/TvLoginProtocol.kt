package com.metrolist.shared.tvlogin

import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.deviceconnect.EcKeyPair
import com.metrolist.shared.deviceconnect.fromBase64
import com.metrolist.shared.deviceconnect.getDefaultDeviceName
import com.metrolist.shared.deviceconnect.isDeviceConnectAllowedClientAddress
import com.metrolist.shared.deviceconnect.sanitizeDeviceName
import com.metrolist.shared.deviceconnect.toBase64
import com.metrolist.shared.settings.Settings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.net.URI

/*
 * A TV without a keyboard receives the sign-in from VibeBox on a phone or a computer in the same home network.
 *
 * Both sides exchange one-time keys and compare six digits made from them. The sender commits to its key before it sees
 * the key of the TV, so someone between them has one chance in a million to get matching digits. The sign-in leaves the
 * sender only after its user has confirmed the digits, encrypted for that TV alone. No server outside the home takes part.
 */

const val TV_LOGIN_PORT = 47820
internal const val TV_LOGIN_GREETING = "VIBEBOX-TV-1 "
internal const val TV_LOGIN_MAX_LINE = 64 * 1024
internal const val TV_LOGIN_CONFIRM_TIMEOUT_MS = 120_000
internal const val TV_LOGIN_REPLY_TIMEOUT_MS = 10_000
private const val TV_LOGIN_LINK = "vibebox://tv-login"

data class TvLoginAddress(
    val host: String,
    val port: Int = TV_LOGIN_PORT,
) {
    override fun toString(): String = "$host:$port"
}

/** What a TV needs to act as the signed-in account. The cookies are ordered: the TV keeps the first ones YouTube accepts. */
@Serializable
class TvLoginCredentials(
    val cookies: List<String>,
    val visitorData: String,
    val dataSyncId: String,
    val authUser: String,
    val accountName: String,
)

internal val tvLoginJson = Json { ignoreUnknownKeys = true }

@Serializable
internal class TvLoginHello(
    val commitment: String,
    val name: String,
)

@Serializable
internal class TvLoginKey(
    val publicKey: String = "",
    val nonce: String = "",
    val name: String = "",
    val busy: Boolean = false,
)

/** Without data the sender's user has declined. */
@Serializable
internal class TvLoginMessage(
    val data: String = "",
)

@Serializable
internal class TvLoginReply(
    val accepted: Boolean,
)

internal class TvLoginKeys(
    val pair: EcKeyPair = DeviceCrypto.generateEcKeyPair(),
    val nonce: ByteArray = DeviceCrypto.secureRandomBytes(32),
) {
    val publicKey: ByteArray get() = pair.publicKeyUncompressed

    fun message(name: String = "") = TvLoginKey(publicKey.toBase64(), nonce.toBase64(), name)
}

internal class TvLoginPeerKey(
    message: TvLoginKey,
) {
    val publicKey = message.publicKey.fromBase64().also { require(it.size in 32..200) { "Unexpected key." } }
    val nonce = message.nonce.fromBase64().also { require(it.size == 32) { "Unexpected nonce." } }
}

internal fun tvLoginCommitment(
    publicKey: ByteArray,
    nonce: ByteArray,
): String = DeviceCrypto.sha256(joined("vibebox-tv-login-commitment".encodeToByteArray(), publicKey, nonce)).toBase64()

/** The digits and the keys that both sides derive from the exchange. */
internal class TvLoginSecrets(
    sharedSecret: ByteArray,
    senderPublicKey: ByteArray,
    senderNonce: ByteArray,
    tvPublicKey: ByteArray,
    tvNonce: ByteArray,
) {
    private val transcript =
        DeviceCrypto.sha256(joined("vibebox-tv-login-1".encodeToByteArray(), senderPublicKey, senderNonce, tvPublicKey, tvNonce))
    private val toTvKey = DeviceCrypto.hkdfSha256(sharedSecret, transcript, "to-tv".encodeToByteArray())
    private val toSenderKey = DeviceCrypto.hkdfSha256(sharedSecret, transcript, "to-sender".encodeToByteArray())

    val code: String =
        DeviceCrypto
            .hkdfSha256(sharedSecret, transcript, "code".encodeToByteArray())
            .take(8)
            .fold(0L) { value, byte -> (value shl 8) or (byte.toLong() and 0xff) }
            .let { (it and Long.MAX_VALUE) % 1_000_000 }
            .toString()
            .padStart(6, '0')

    fun sealForTv(text: String): String = DeviceCrypto.aesGcmEncrypt(toTvKey, text.encodeToByteArray(), transcript).toBase64()

    fun openOnTv(data: String): String = DeviceCrypto.aesGcmDecrypt(toTvKey, data.fromBase64(), transcript).decodeToString()

    fun sealForSender(text: String): String = DeviceCrypto.aesGcmEncrypt(toSenderKey, text.encodeToByteArray(), transcript).toBase64()

    fun openOnSender(data: String): String = DeviceCrypto.aesGcmDecrypt(toSenderKey, data.fromBase64(), transcript).decodeToString()
}

private fun joined(vararg parts: ByteArray): ByteArray =
    ByteArrayOutputStream()
        .apply {
            parts.forEach { part ->
                write(part.size ushr 8)
                write(part.size)
                write(part)
            }
        }.toByteArray()

/** "482913" is easier to compare as "482 913". */
fun tvLoginCodeForReading(code: String): String = code.chunked(3).joinToString(" ")

internal fun ownDeviceName(): String = sanitizeDeviceName(Settings.shared.deviceConnectDeviceName.ifBlank(::getDefaultDeviceName))

internal fun Socket.writeLine(line: String) {
    getOutputStream().run {
        write((line + "\n").encodeToByteArray())
        flush()
    }
}

/** Null when the other side has closed the connection. */
internal fun InputStream.readLimitedLine(): String? {
    val line = ByteArrayOutputStream()
    while (true) {
        val byte = read()
        if (byte < 0) return null
        if (byte == '\n'.code) return line.toByteArray().decodeToString().removeSuffix("\r")
        if (line.size() >= TV_LOGIN_MAX_LINE) throw IOException("The line is too long.")
        line.write(byte)
    }
}

internal fun tvLoginPageUrl(address: TvLoginAddress): String = "http://$address/"

internal fun tvLoginAppLink(address: TvLoginAddress): String = "$TV_LOGIN_LINK?host=${address.host}&port=${address.port}"

/** The link from the page that the QR code opens. Only an address inside the home network is accepted. */
fun parseTvLoginLink(link: String): TvLoginAddress? {
    if (!link.startsWith("$TV_LOGIN_LINK?", ignoreCase = true)) return null
    val query =
        link
            .substringAfter('?')
            .substringBefore('#')
            .split('&')
            .associate { it.substringBefore('=') to it.substringAfter('=', "") }
    return tvLoginAddress(query["host"].orEmpty(), query["port"].orEmpty())
}

/** What a person copies from the TV by hand: "192.168.1.101", with or without the port or "http://". */
fun parseTvLoginAddress(text: String): TvLoginAddress? {
    val trimmed = text.trim()
    val uri = runCatching { URI(if ("://" in trimmed) trimmed else "http://$trimmed") }.getOrNull() ?: return null
    return tvLoginAddress(uri.host.orEmpty(), if (uri.port == -1) TV_LOGIN_PORT.toString() else uri.port.toString())
}

private val ipv4Address = Regex("""\d{1,3}(\.\d{1,3}){3}""")

private fun tvLoginAddress(
    host: String,
    port: String,
): TvLoginAddress? {
    val number = port.toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null
    if (!ipv4Address.matches(host) || host.split('.').any { it.toInt() > 255 } || !isDeviceConnectAllowedClientAddress(host)) return null
    return TvLoginAddress(host, number)
}
