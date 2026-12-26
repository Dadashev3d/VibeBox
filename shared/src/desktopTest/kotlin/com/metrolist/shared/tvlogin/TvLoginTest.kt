package com.metrolist.shared.tvlogin

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class TvLoginTest {
    private val pageText = TvLoginPageText("Вход <ТВ>", "Текст", "Открыть", "Подсказка")
    private val credentials = TvLoginCredentials(listOf("SAPISID=new", "SAPISID=old"), "visitor", "sync", "0", "Проверка")

    private fun withTv(
        lifetime: Duration = 1.minutes,
        localHost: () -> String? = { "127.0.0.1" },
        signIn: suspend (TvLoginCredentials) -> Boolean = { true },
        test: suspend CoroutineScope.(TvLoginReceiver, TvLoginAddress) -> Unit,
    ) = runBlocking {
        withTimeout(30.seconds) {
            val receiver = TvLoginReceiver(pageText, "Телевизор", port = 0, lifetime, localHost, signIn)
            val running = launch { receiver.run() }
            try {
                val address = receiver.waiting().address
                test(receiver, address)
            } finally {
                running.cancelAndJoin()
            }
        }
    }

    private suspend fun TvLoginReceiver.waiting() = state.first { it is TvLoginState.Waiting } as TvLoginState.Waiting

    private suspend fun TvLoginReceiver.failure() =
        (state.first { it is TvLoginState.Waiting && it.lastAttempt != null } as TvLoginState.Waiting).lastAttempt

    private suspend fun connect(address: TvLoginAddress) = assertIs<TvLoginConnection.Ready>(connectToTv(address, "Телефон")).link

    @Test
    fun signInReachesTheTvAfterBothShowTheSameDigits() {
        val received = CompletableDeferred<TvLoginCredentials>()
        withTv(signIn = { received.complete(it) }) { tv, address ->
            val link = connect(address)
            val comparing = assertIs<TvLoginState.Comparing>(tv.state.first { it is TvLoginState.Comparing })
            assertEquals(link.code, comparing.code)
            assertEquals(6, link.code.length)
            assertEquals("Телефон", comparing.deviceName)
            assertEquals("Телевизор", link.tvName)
            assertFalse(received.isCompleted)

            assertEquals(TvLoginResult.SIGNED_IN, link.send(credentials))
            assertEquals(credentials.cookies, received.await().cookies)
            assertEquals("Проверка", received.await().accountName)
            assertEquals(TvLoginState.Done("Проверка"), tv.state.first { it is TvLoginState.Done })
        }
    }

    @Test
    fun refusedSignInReturnsToTheCodeAndTellsBothSides() =
        withTv(signIn = { false }) { tv, address ->
            assertEquals(TvLoginResult.NOT_ACCEPTED, connect(address).send(credentials))
            assertEquals(TvLoginFailure.NOT_ACCEPTED, tv.failure())
        }

    @Test
    fun brokenCheckCountsAsRefused() =
        withTv(signIn = { error("no internet") }) { tv, address ->
            assertEquals(TvLoginResult.NOT_ACCEPTED, connect(address).send(credentials))
            assertEquals(TvLoginFailure.NOT_ACCEPTED, tv.failure())
        }

    @Test
    fun declinedDigitsShareNothing() {
        var asked = false
        withTv(signIn = { true.also { asked = true } }) { tv, address ->
            val link = connect(address)
            tv.state.first { it is TvLoginState.Comparing }
            link.decline()
            assertEquals(TvLoginFailure.DECLINED, tv.failure())
            assertFalse(asked)
            // The next attempt works on the same address.
            assertEquals(TvLoginResult.SIGNED_IN, connect(address).send(credentials))
        }
    }

    @Test
    fun lostPhoneReturnsToTheCode() =
        withTv { tv, address ->
            val keys = TvLoginKeys()
            Socket(address.host, address.port).use { socket ->
                socket.writeLine(
                    TV_LOGIN_GREETING + tvLoginJson.encodeToString(TvLoginHello(tvLoginCommitment(keys.publicKey, keys.nonce), "Телефон")),
                )
                socket.getInputStream().readLimitedLine()
                socket.writeLine(tvLoginJson.encodeToString(keys.message()))
                tv.state.first { it is TvLoginState.Comparing }
            }
            assertEquals(TvLoginFailure.INTERRUPTED, tv.failure())
        }

    @Test
    fun secondPhoneWaitsForTheFirst() =
        withTv { tv, address ->
            val first = connect(address)
            tv.state.first { it is TvLoginState.Comparing }
            assertEquals(TvLoginConnection.Busy, connectToTv(address, "Второй"))
            assertEquals(TvLoginResult.SIGNED_IN, first.send(credentials))
        }

    @Test
    fun changedKeyIsRejectedBeforeAnyDigitsAreShown() =
        withTv { tv, address ->
            val promised = TvLoginKeys()
            Socket(address.host, address.port).use { socket ->
                val commitment = tvLoginCommitment(promised.publicKey, promised.nonce)
                socket.writeLine(TV_LOGIN_GREETING + tvLoginJson.encodeToString(TvLoginHello(commitment, "Телефон")))
                socket.getInputStream().readLimitedLine()
                socket.writeLine(tvLoginJson.encodeToString(TvLoginKeys().message()))
                assertNull(socket.getInputStream().readLimitedLine())
            }
            assertNull(tv.waiting().lastAttempt)
        }

    @Test
    fun someoneBetweenThePhoneAndTheTvGetsDifferentDigits() {
        val phone = TvLoginKeys()
        val tv = TvLoginKeys()
        val between = TvLoginKeys()

        fun secrets(
            own: TvLoginKeys,
            sender: TvLoginKeys,
            receiver: TvLoginKeys,
        ): TvLoginSecrets {
            val other = if (own === sender) receiver else sender
            val shared =
                com.metrolist.shared.deviceconnect.DeviceCrypto
                    .deriveSharedSecret(own.pair.privateKeyPkcs8, other.publicKey)
            return TvLoginSecrets(shared, sender.publicKey, sender.nonce, receiver.publicKey, receiver.nonce)
        }
        assertEquals(secrets(phone, phone, tv).code, secrets(tv, phone, tv).code)
        val onPhone = secrets(phone, phone, between)
        val onTv = secrets(tv, between, tv)
        assertNotEquals(onPhone.code, onTv.code)
        assertFailsWith<Exception> { onTv.openOnTv(onPhone.sealForTv("cookie")) }
    }

    @Test
    fun codeExpiresAndClosesTheAddress() =
        withTv(lifetime = 300.milliseconds) { tv, address ->
            assertEquals(TvLoginState.Expired, tv.state.first { it is TvLoginState.Expired })
            delay(300)
            assertEquals(TvLoginConnection.Unreachable, connectToTv(address, "Телефон"))
        }

    @Test
    fun begunSignInOutlivesTheCode() =
        withTv(lifetime = 500.milliseconds) { tv, address ->
            val link = connect(address)
            tv.state.first { it is TvLoginState.Comparing }
            delay(1_000)
            assertEquals(TvLoginResult.SIGNED_IN, link.send(credentials))
            assertIs<TvLoginState.Done>(tv.state.first { it is TvLoginState.Done })
        }

    @Test
    fun codeAppearsWhenTheNetworkDoes() =
        runBlocking {
            withTimeout(20.seconds) {
                var host: String? = null
                val tv = TvLoginReceiver(pageText, "Телевизор", port = 0, localHost = { host }, signIn = { true })
                val running = launch { tv.run() }
                tv.state.first { it is TvLoginState.NoNetwork }
                host = "192.168.1.5"
                assertEquals("192.168.1.5", tv.waiting().address.host)
                running.cancelAndJoin()
            }
        }

    @Test
    fun takenPortDoesNotPreventTheSignIn() =
        runBlocking {
            withTimeout(20.seconds) {
                ServerSocket(0).use { taken ->
                    val tv = TvLoginReceiver(pageText, "Телевизор", taken.localPort, localHost = { "127.0.0.1" }, signIn = { true })
                    val running = launch { tv.run() }
                    val address = tv.waiting().address
                    assertNotEquals(taken.localPort, address.port)
                    assertEquals(TvLoginResult.SIGNED_IN, connect(address).send(credentials))
                    running.cancelAndJoin()
                }
            }
        }

    @Test
    fun pageOpensTheAppAndNothingElseIsServed() =
        withTv { _, address ->
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                val page = URI(tvLoginPageUrl(address)).toURL().openConnection() as HttpURLConnection
                assertEquals(200, page.responseCode)
                val html = page.inputStream.use { it.readBytes().decodeToString() }
                val link = Regex("href=\"([^\"]+)\"").find(html)!!.groupValues[1].replace("&amp;", "&")
                assertEquals(address, parseTvLoginLink(link))
                assertTrue("Вход &lt;ТВ&gt;" in html)
                assertFalse("<script" in html)
                val other = URI(tvLoginPageUrl(address) + "favicon.ico").toURL().openConnection() as HttpURLConnection
                assertEquals(404, other.responseCode)
            }
        }

    @Test
    fun tvIsFoundInTheNetwork() =
        runBlocking {
            withTimeout(20.seconds) {
                val port = java.net.DatagramSocket(0).use { it.localPort }
                val answering = launch { answerTvLoginSearches(45_678, "Телевизор в зале", port) }
                val found = findTvsWaitingForLogin(port) { listOf(InetAddress.getLoopbackAddress()) }.first { it.isNotEmpty() }
                assertEquals(listOf(FoundTv("Телевизор в зале", TvLoginAddress("127.0.0.1", 45_678))), found)
                answering.cancelAndJoin()
            }
        }

    @Test
    fun searchAsksNeighboursButNotItself() {
        val targets = searchTargets(listOf(byteArrayOf(192.toByte(), 168.toByte(), 1, 200.toByte())), round = 0).map { it.hostAddress }
        assertEquals(listOf("255.255.255.255", "192.168.1.255"), targets.take(2))
        assertEquals(255, targets.size)
        assertFalse("192.168.1.200" in targets)
        assertTrue("192.168.1.101" in targets)
        assertEquals(2, searchTargets(listOf(byteArrayOf(10, 0, 0, 2)), round = 1).size)
    }

    @Test
    fun onlyHomeAddressesAreAccepted() {
        assertEquals(TvLoginAddress("192.168.1.101", 47_820), parseTvLoginLink("vibebox://tv-login?host=192.168.1.101&port=47820"))
        listOf(
            "vibebox://tv-login?host=8.8.8.8&port=47820",
            "vibebox://tv-login?host=evil.example&port=47820",
            "vibebox://tv-login?host=192.168.1.101&port=80",
            "vibebox://tv-login?host=192.168.1.101",
            "vibebox://open?host=192.168.1.101&port=47820",
            "https://tv-login?host=192.168.1.101&port=47820",
        ).forEach { assertNull(parseTvLoginLink(it), it) }
        assertEquals(TvLoginAddress("192.168.1.101"), parseTvLoginAddress(" 192.168.1.101 "))
        assertEquals(TvLoginAddress("192.168.1.101", 50_000), parseTvLoginAddress("http://192.168.1.101:50000/"))
        listOf("", "192.168.1", "192.168.1.999", "1.1.1.1", "tv.local", "abc").forEach { assertNull(parseTvLoginAddress(it), it) }
    }

    @Test
    fun olderCookiesAreTriedWhenTheRenewedOnesAreRefused() =
        runBlocking {
            val tried = mutableListOf<String>()
            assertTrue(firstAcceptedCookie(listOf("SAPISID=new", "SAPISID=old")) { tried.add(it) && it == "SAPISID=old" })
            assertEquals(listOf("SAPISID=new", "SAPISID=old"), tried)
            assertFalse(firstAcceptedCookie(listOf("other=1")) { true })
        }

    /** The pictures are read back by an independent decoder, see tools/tmp/qr_check.py. */
    @Test
    fun codesAreDrawnForEverySize() {
        val folder = File("build/tvlogin-qr").also { it.mkdirs() }
        listOf(1, 14, 15, 26, 27, 42, 43, 62, 63, 84).forEach { length ->
            val text = "http://192.168.100.101:47820/".padEnd(length, 'x').take(length)
            val code = QrCode.encode(text)
            File(folder, "$length.txt").writeText(
                text + "\n" + (0 until code.size).joinToString("\n") { y ->
                    (0 until code.size).joinToString("") { x -> if (code.isDark(x, y)) "1" else "0" }
                },
            )
        }
        assertFailsWith<IllegalArgumentException> { QrCode.encode("x".repeat(85)) }
    }
}
