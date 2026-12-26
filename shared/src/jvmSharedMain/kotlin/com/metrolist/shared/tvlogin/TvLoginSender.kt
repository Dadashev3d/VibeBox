package com.metrolist.shared.tvlogin

import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.auth.YouTubeCookieUpdates
import com.metrolist.shared.auth.hasSupportedYouTubeAuthCookie
import com.metrolist.shared.deviceconnect.DeviceCrypto
import com.metrolist.shared.deviceconnect.sanitizeDeviceName
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.utils.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.net.InetSocketAddress
import java.net.Socket

sealed interface TvLoginConnection {
    class Ready(
        val link: TvLoginLink,
    ) : TvLoginConnection

    /** Another phone is signing this TV in. */
    data object Busy : TvLoginConnection

    data object Unreachable : TvLoginConnection
}

enum class TvLoginResult {
    SIGNED_IN,
    NOT_ACCEPTED,

    /** The TV has not answered, so it is unknown whether it signed in. */
    NO_ANSWER,
}

/** An exchange with one TV. Nothing about the account is sent before [send]. */
class TvLoginLink internal constructor(
    private val socket: Socket,
    private val secrets: TvLoginSecrets,
    val tvName: String,
) {
    /** Six digits that the TV shows too. */
    val code: String get() = secrets.code

    suspend fun send(credentials: TvLoginCredentials): TvLoginResult =
        withContext(Dispatchers.IO) {
            try {
                socket.closedOnCancel {
                    socket.soTimeout = SIGN_IN_TIMEOUT_MS
                    val message = TvLoginMessage(secrets.sealForTv(tvLoginJson.encodeToString(credentials)))
                    socket.writeLine(tvLoginJson.encodeToString(message))
                    val answer = socket.getInputStream().readLimitedLine() ?: return@closedOnCancel TvLoginResult.NO_ANSWER
                    if (tvLoginJson.decodeFromString<TvLoginReply>(secrets.openOnSender(answer)).accepted) {
                        TvLoginResult.SIGNED_IN
                    } else {
                        TvLoginResult.NOT_ACCEPTED
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.w(TAG, "Sending the sign-in to the TV failed type=${e::class.simpleName}")
                TvLoginResult.NO_ANSWER
            } finally {
                socket.close()
            }
        }

    /** Tells the TV that the digits were not confirmed. Safe to call after [send]. */
    suspend fun decline() {
        withContext(Dispatchers.IO) {
            if (!socket.isClosed) {
                val _ = runCatching { socket.writeLine(tvLoginJson.encodeToString(TvLoginMessage())) }
                socket.close()
            }
        }
    }

    private companion object {
        // The TV asks YouTube twice at most, and each question may be repeated.
        const val SIGN_IN_TIMEOUT_MS = 90_000
    }
}

private const val TAG = "TvLogin"
private const val CONNECT_TIMEOUT_MS = 5_000

suspend fun connectToTv(
    address: TvLoginAddress,
    deviceName: String = ownDeviceName(),
): TvLoginConnection =
    withContext(Dispatchers.IO) {
        val socket = Socket()
        var connected = false
        try {
            socket.closedOnCancel {
                socket.connect(InetSocketAddress(address.host, address.port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = TV_LOGIN_REPLY_TIMEOUT_MS
                val keys = TvLoginKeys()
                val hello = TvLoginHello(tvLoginCommitment(keys.publicKey, keys.nonce), deviceName)
                socket.writeLine(TV_LOGIN_GREETING + tvLoginJson.encodeToString(hello))
                val answer = socket.getInputStream().readLimitedLine() ?: return@closedOnCancel TvLoginConnection.Unreachable
                val message = tvLoginJson.decodeFromString<TvLoginKey>(answer)
                if (message.busy) return@closedOnCancel TvLoginConnection.Busy
                val tv = TvLoginPeerKey(message)
                val secrets =
                    TvLoginSecrets(
                        sharedSecret = DeviceCrypto.deriveSharedSecret(keys.pair.privateKeyPkcs8, tv.publicKey),
                        senderPublicKey = keys.publicKey,
                        senderNonce = keys.nonce,
                        tvPublicKey = tv.publicKey,
                        tvNonce = tv.nonce,
                    )
                socket.writeLine(tvLoginJson.encodeToString(keys.message()))
                connected = true
                TvLoginConnection.Ready(TvLoginLink(socket, secrets, sanitizeDeviceName(message.name)))
            }
        } catch (e: CancellationException) {
            connected = false
            throw e
        } catch (e: Exception) {
            Logger.w(TAG, "The TV did not answer type=${e::class.simpleName}")
            TvLoginConnection.Unreachable
        } finally {
            if (!connected) socket.close()
        }
    }

/** The sign-in of this phone or computer, or null when there is none. */
fun currentTvLoginCredentials(): TvLoginCredentials? {
    val auth = AuthManager()
    if (!auth.isLoggedIn) return null
    return TvLoginCredentials(
        // Renewed cookies take over here only after a restart, so the TV gets both and keeps the ones that work.
        cookies = listOf(YouTubeCookieUpdates.renewedCookie(), Settings.shared.innerTubeCookie).filter(String::isNotBlank).distinct(),
        visitorData = auth.visitorData,
        dataSyncId = auth.dataSyncId,
        authUser = auth.authUser,
        accountName = auth.accountName,
    )
}

/** Signs this TV in with the first cookies that YouTube accepts. */
suspend fun signInWithTvLogin(credentials: TvLoginCredentials): Boolean {
    val auth = AuthManager()
    return firstAcceptedCookie(credentials.cookies) { cookie ->
        auth.validateAndSaveCredentials(cookie, credentials.visitorData, credentials.dataSyncId, credentials.authUser)
    }
}

internal suspend fun firstAcceptedCookie(
    cookies: List<String>,
    accept: suspend (String) -> Boolean,
): Boolean = cookies.take(2).any { hasSupportedYouTubeAuthCookie(it) && accept(it) }
