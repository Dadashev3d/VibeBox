package com.metrolist.shared.tvlogin

import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.deviceconnect.getLocalIpV4Address
import com.metrolist.shared.deviceconnect.isDeviceConnectAllowedClientAddress
import com.metrolist.shared.deviceconnect.sanitizeDeviceName
import com.metrolist.shared.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

sealed interface TvLoginState {
    data object Starting : TvLoginState

    data object NoNetwork : TvLoginState

    /** Waits for a phone or a computer. [lastAttempt] tells why the previous one did not work. */
    data class Waiting(
        val address: TvLoginAddress,
        val lastAttempt: TvLoginFailure? = null,
    ) : TvLoginState

    data class Comparing(
        val code: String,
        val deviceName: String,
    ) : TvLoginState

    data class SigningIn(
        val accountName: String,
    ) : TvLoginState

    data class Done(
        val accountName: String,
    ) : TvLoginState

    data object Expired : TvLoginState
}

enum class TvLoginFailure {
    DECLINED,
    INTERRUPTED,
    NOT_ACCEPTED,
}

/** The texts of the page that the QR code opens in the browser of a phone. */
class TvLoginPageText(
    val title: String,
    val body: String,
    val button: String,
    val hint: String,
)

/** The TV side: shows an address and takes the sign-in from a phone or a computer in the same home network. */
class TvLoginReceiver(
    private val pageText: TvLoginPageText,
    private val deviceName: String = ownDeviceName(),
    private val port: Int = TV_LOGIN_PORT,
    private val lifetime: Duration = 10.minutes,
    private val localHost: () -> String? = ::getLocalIpV4Address,
    private val signIn: suspend (TvLoginCredentials) -> Boolean,
) {
    private val mutableState = MutableStateFlow<TvLoginState>(TvLoginState.Starting)
    val state: StateFlow<TvLoginState> = mutableState.asStateFlow()

    // One phone at a time, so that the digits on the screen always belong to one exchange.
    private val exchange = Semaphore(1)
    private val connections = Semaphore(MAX_CONNECTIONS)

    /** Runs until the sign-in is done or the code expires; cancel it to close the address. */
    suspend fun run() {
        mutableState.value = TvLoginState.Starting
        try {
            withContext(Dispatchers.IO) { openServer().use { serve(it) } }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            Logger.w(TAG, "TV sign-in address closed type=${e::class.simpleName}")
            mutableState.value = TvLoginState.Expired
        }
    }

    private fun openServer(): ServerSocket =
        try {
            bind(port)
        } catch (_: IOException) {
            bind(0)
        }

    private fun bind(port: Int): ServerSocket {
        val server = ServerSocket()
        try {
            server.reuseAddress = true
            server.bind(InetSocketAddress(port), 16)
            return server
        } catch (e: IOException) {
            server.close()
            throw e
        }
    }

    private suspend fun serve(server: ServerSocket) =
        coroutineScope {
            launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    server.close()
                }
            }
            launch { watchAddress(server.localPort) }
            launch { answerTvLoginSearches(server.localPort, deviceName) }
            launch { accept(server, this@coroutineScope) }
            val _ = withTimeoutOrNull(lifetime) { state.first { it is TvLoginState.Done } }
            // An exchange that has begun may finish and answer the phone; a new one can no longer begin.
            exchange.acquire()
            if (state.value !is TvLoginState.Done) mutableState.value = TvLoginState.Expired
            coroutineContext.job.cancelChildren()
        }

    private suspend fun watchAddress(port: Int) {
        while (true) {
            val address = localHost()?.let { TvLoginAddress(it, port) }
            mutableState.update { current ->
                when (current) {
                    TvLoginState.Starting, TvLoginState.NoNetwork, is TvLoginState.Waiting -> {
                        if (address == null) {
                            TvLoginState.NoNetwork
                        } else {
                            TvLoginState.Waiting(address, (current as? TvLoginState.Waiting)?.lastAttempt)
                        }
                    }

                    else -> {
                        current
                    }
                }
            }
            delay(ADDRESS_CHECK)
        }
    }

    private suspend fun accept(
        server: ServerSocket,
        scope: CoroutineScope,
    ) {
        while (scope.isActive) {
            val socket =
                try {
                    server.accept()
                } catch (e: IOException) {
                    scope.coroutineContext.job.ensureActive()
                    throw e
                }
            if (!isDeviceConnectAllowedClientAddress(socket.inetAddress?.hostAddress) || !connections.tryAcquire()) {
                socket.close()
                continue
            }
            val _ =
                scope.launch {
                    try {
                        socket.closedOnCancel { answer(socket) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Logger.w(TAG, "TV sign-in connection failed type=${e::class.simpleName}")
                    } finally {
                        socket.close()
                        connections.release()
                    }
                }
        }
    }

    private suspend fun answer(socket: Socket) {
        socket.soTimeout = TV_LOGIN_REPLY_TIMEOUT_MS
        val firstLine = socket.getInputStream().readLimitedLine() ?: return
        if (firstLine.startsWith("GET ")) {
            answerBrowser(socket, firstLine)
        } else if (firstLine.startsWith(TV_LOGIN_GREETING)) {
            if (exchange.tryAcquire()) {
                try {
                    receive(socket, tvLoginJson.decodeFromString<TvLoginHello>(firstLine.removePrefix(TV_LOGIN_GREETING)))
                } finally {
                    exchange.release()
                }
            } else {
                socket.writeLine(tvLoginJson.encodeToString(TvLoginKey(busy = true)))
            }
        }
    }

    private fun answerBrowser(
        socket: Socket,
        requestLine: String,
    ) {
        val input = socket.getInputStream()
        var headers = 0
        while (headers++ < 100 && !input.readLimitedLine().isNullOrEmpty()) Unit
        val found = requestLine.split(' ').getOrNull(1)?.substringBefore('?') == "/"
        // The address that this phone has already reached.
        val address = TvLoginAddress(socket.localAddress.hostAddress.orEmpty(), socket.localPort)
        val body = if (found) tvLoginPage(pageText, address).encodeToByteArray() else ByteArray(0)
        val head =
            listOf(
                if (found) "HTTP/1.1 200 OK" else "HTTP/1.1 404 Not Found",
                "Content-Type: text/html; charset=utf-8",
                "Content-Length: ${body.size}",
                "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'",
                "Referrer-Policy: no-referrer",
                "Cache-Control: no-store",
                "Connection: close",
            ).joinToString("\r\n", postfix = "\r\n\r\n")
        socket.getOutputStream().run {
            write(head.encodeToByteArray())
            write(body)
            flush()
        }
    }

    private suspend fun receive(
        socket: Socket,
        hello: TvLoginHello,
    ) {
        val waiting = mutableState.value as? TvLoginState.Waiting ?: return
        var failure: TvLoginFailure? = null
        try {
            val input = socket.getInputStream()
            val keys = TvLoginKeys()
            socket.writeLine(tvLoginJson.encodeToString(keys.message(deviceName)))
            val peer = TvLoginPeerKey(tvLoginJson.decodeFromString(input.readLimitedLine() ?: return))
            if (tvLoginCommitment(peer.publicKey, peer.nonce) != hello.commitment) return
            val secrets =
                TvLoginSecrets(
                    sharedSecret = DeviceCrypto.deriveSharedSecret(keys.pair.privateKeyPkcs8, peer.publicKey),
                    senderPublicKey = peer.publicKey,
                    senderNonce = peer.nonce,
                    tvPublicKey = keys.publicKey,
                    tvNonce = keys.nonce,
                )
            failure = TvLoginFailure.INTERRUPTED
            mutableState.value = TvLoginState.Comparing(secrets.code, sanitizeDeviceName(hello.name))
            socket.soTimeout = TV_LOGIN_CONFIRM_TIMEOUT_MS
            val message = tvLoginJson.decodeFromString<TvLoginMessage>(input.readLimitedLine() ?: return)
            if (message.data.isEmpty()) {
                failure = TvLoginFailure.DECLINED
                return
            }
            val credentials = tvLoginJson.decodeFromString<TvLoginCredentials>(secrets.openOnTv(message.data))
            mutableState.value = TvLoginState.SigningIn(credentials.accountName)
            val accepted =
                try {
                    signIn(credentials)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Logger.w(TAG, "TV sign-in check failed type=${e::class.simpleName}")
                    false
                }
            if (accepted) mutableState.value = TvLoginState.Done(credentials.accountName) else failure = TvLoginFailure.NOT_ACCEPTED
            // The TV is signed in or not regardless of whether the sender still listens.
            runCatching { socket.writeLine(secrets.sealForSender(tvLoginJson.encodeToString(TvLoginReply(accepted)))) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Logger.w(TAG, "TV sign-in exchange failed type=${e::class.simpleName}")
        } finally {
            mutableState.update { if (it is TvLoginState.Done) it else waiting.copy(lastAttempt = failure) }
        }
    }

    private companion object {
        const val TAG = "TvLogin"
        const val MAX_CONNECTIONS = 8
        val ADDRESS_CHECK = 5.seconds
    }
}

/** Socket calls do not notice a cancelled coroutine, so cancellation closes the socket under them. */
internal suspend fun <T> Socket.closedOnCancel(block: suspend () -> T): T =
    coroutineScope {
        var finished = false
        val closer =
            launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    if (!finished) close()
                }
            }
        try {
            block()
        } finally {
            finished = true
            closer.cancel()
        }
    }

internal fun tvLoginPage(
    text: TvLoginPageText,
    address: TvLoginAddress,
): String {
    fun String.html() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    return """
        <!doctype html><html><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1"><title>VibeBox</title>
        <style>
        body{margin:0;min-height:100vh;display:flex;align-items:center;justify-content:center;background:#0f1a1d;color:#eef6f7;font:18px/1.45 sans-serif}
        main{max-width:420px;padding:28px}h1{font-size:28px;line-height:1.2;margin:0 0 12px}p{margin:0 0 24px}
        a{display:block;padding:18px;border-radius:30px;background:#8fd8e3;color:#062024;font-weight:700;text-align:center;text-decoration:none}
        small{display:block;margin-top:24px;color:#a9bfc4;font-size:15px}
        </style></head><body><main><h1>${text.title.html()}</h1><p>${text.body.html()}</p>
        <a href="${tvLoginAppLink(address).html()}">${text.button.html()}</a><small>${text.hint.html()}</small></main></body></html>
        """.trimIndent()
}
