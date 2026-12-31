package com.marcusrosado.uchi

import com.marcusrosado.uchi.data.GitHub
import com.marcusrosado.uchi.data.OtherAccount
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GitHubTest {
    /** Asks a stand-in for GitHub, where every token is [login]'s. */
    private fun ask(login: String, owner: String): String = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
        thread(isDaemon = true) {
            server.accept().use { call ->
                val lines = call.getInputStream().bufferedReader()
                while (lines.readLine().isNotEmpty()) Unit
                val body = """{"login":"$login"}"""
                call.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
            }
        }
        runBlocking { GitHub("token", owner, "http://${server.inetAddress.hostAddress}:${server.localPort}").login() }
    }

    @Test fun `the owner's token is taken, however the name is written`() = assertEquals("Alex", ask("Alex", "alex"))

    @Test fun `a token from another account is refused`() {
        assertThrows(OtherAccount::class.java) { ask("somebody", "alex") }
    }
}
