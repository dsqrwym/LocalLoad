package org.dsqrwym.localload.engine

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.Test
import kotlin.test.assertEquals

class LoopbackHarnessTest {
    @Test
    fun servesKeepAliveRequestsAndClosesCleanly() {
        val payload = "hello-localload".encodeToByteArray()
        LoopbackServerHarness(responsePayload = payload).use { server ->
            val client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .build()
            val request = HttpRequest.newBuilder(URI.create("${server.baseUrl}/ping"))
                .GET()
                .build()

            repeat(5) {
                val response = client.send(request, HttpResponse.BodyHandlers.ofString())
                assertEquals(200, response.statusCode())
                assertEquals("hello-localload", response.body())
            }
        }
    }
}
