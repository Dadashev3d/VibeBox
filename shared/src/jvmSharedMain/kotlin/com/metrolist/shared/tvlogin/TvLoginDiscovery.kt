package com.metrolist.shared.tvlogin

import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.deviceconnect.deviceConnectLanIpv4Addresses
import com.metrolist.shared.deviceconnect.isDeviceConnectAllowedClientAddress
import com.metrolist.shared.deviceconnect.sanitizeDeviceName
import com.metrolist.shared.utils.Logger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

data class FoundTv(
    val name: String,
    val address: TvLoginAddress,
)

private const val TAG = "TvLogin"
private const val QUESTION = "VIBEBOX-TV-1? "
private const val ANSWER = "VIBEBOX-TV-1! "
private const val MAX_PACKET = 512
private val searchInterval = 3.seconds

/** On the TV: tells phones and computers that ask in the home network where the sign-in waits. */
internal suspend fun answerTvLoginSearches(
    loginPort: Int,
    deviceName: String,
    port: Int = TV_LOGIN_PORT,
) {
    withContext(Dispatchers.IO) {
        try {
            DatagramSocket(port).use { socket ->
                socket.closedOnCancel<Unit> {
                    while (true) {
                        val packet = DatagramPacket(ByteArray(MAX_PACKET), MAX_PACKET)
                        socket.receive(packet)
                        val question = packet.data.decodeToString(0, packet.length)
                        val id = question.removePrefix(QUESTION).trim()
                        if (!question.startsWith(QUESTION) || id.length !in 8..64 ||
                            !isDeviceConnectAllowedClientAddress(packet.address?.hostAddress)
                        ) {
                            continue
                        }
                        val answer = "$ANSWER$id $loginPort $deviceName".encodeToByteArray()
                        val _ = runCatching { socket.send(DatagramPacket(answer, answer.size, packet.socketAddress)) }
                    }
                }
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            // The QR code and the address on the screen still work.
            Logger.w(TAG, "TV cannot answer searches type=${e::class.simpleName}")
        }
    }
}

/** Looks for TVs that wait for a sign-in until it is cancelled. */
fun findTvsWaitingForLogin(): Flow<List<FoundTv>> =
    findTvsWaitingForLogin(TV_LOGIN_PORT) { searchTargets(deviceConnectLanIpv4Addresses().map(InetAddress::getAddress), it) }

internal fun findTvsWaitingForLogin(
    port: Int,
    targets: (round: Int) -> List<InetAddress>,
): Flow<List<FoundTv>> =
    channelFlow {
        val id = DeviceCrypto.secureRandomBytes(8).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        val question = (QUESTION + id).encodeToByteArray()
        val found = LinkedHashMap<String, FoundTv>()
        send(emptyList())
        DatagramSocket().use { socket ->
            socket.broadcast = true
            launch {
                var round = 0
                while (true) {
                    targets(round++).forEachIndexed { index, target ->
                        val _ = runCatching { socket.send(DatagramPacket(question, question.size, target, port)) }
                        // A burst of packets to unused addresses is easily dropped.
                        if (index % 16 == 15) delay(20.milliseconds)
                    }
                    delay(searchInterval)
                }
            }
            socket.closedOnCancel<Unit> {
                while (true) {
                    val packet = DatagramPacket(ByteArray(MAX_PACKET), MAX_PACKET)
                    try {
                        socket.receive(packet)
                    } catch (e: IOException) {
                        currentCoroutineContext().ensureActive()
                        // Windows reports an unused address here; the search goes on.
                        if (socket.isClosed) throw e
                        continue
                    }
                    val tv = parseAnswer(packet, id) ?: continue
                    if (found.size < 16 && found.put(tv.address.host, tv) != tv) send(found.values.toList())
                }
            }
        }
    }.flowOn(Dispatchers.IO)

private fun parseAnswer(
    packet: DatagramPacket,
    id: String,
): FoundTv? {
    val text = packet.data.decodeToString(0, packet.length)
    if (!text.startsWith("$ANSWER$id ")) return null
    val (port, name) = text.removePrefix("$ANSWER$id ").split(' ', limit = 2).takeIf { it.size == 2 } ?: return null
    // The TV is where the answer came from, whatever it says about itself.
    val address = parseTvLoginAddress("${packet.address?.hostAddress}:$port") ?: return null
    return FoundTv(sanitizeDeviceName(name).ifBlank { address.host }, address)
}

/** Broadcasts first; many routers drop them, so every other round also asks each neighbour. */
internal fun searchTargets(
    ownAddresses: List<ByteArray>,
    round: Int,
): List<InetAddress> {
    fun neighbour(
        own: ByteArray,
        last: Int,
    ) = InetAddress.getByAddress(own.copyOf().also { it[3] = last.toByte() })

    val broadcasts = listOf(InetAddress.getByName("255.255.255.255")) + ownAddresses.map { neighbour(it, 255) }
    if (round % 2 != 0) return broadcasts
    return broadcasts + ownAddresses.flatMap { own -> (1..254).filter { it.toByte() != own[3] }.map { neighbour(own, it) } }
}

private suspend fun <T> DatagramSocket.closedOnCancel(block: suspend () -> T): T =
    coroutineScope {
        val closer =
            launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    close()
                }
            }
        try {
            block()
        } finally {
            closer.cancel()
        }
    }
