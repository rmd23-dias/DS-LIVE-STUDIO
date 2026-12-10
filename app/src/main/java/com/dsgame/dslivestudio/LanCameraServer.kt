package com.dsgame.dslivestudio

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/** Minimal LAN JPEG snapshot endpoint for a companion phone. */
class LanCameraServer(
    private val port: Int,
    private val frameProvider: () -> ByteArray?
) {
    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    private var acceptThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        acceptThread = Thread {
            try {
                server = ServerSocket(port)
                while (running.get()) {
                    val client = server?.accept() ?: break
                    Thread { serve(client) }.apply { isDaemon = true; start() }
                }
            } catch (_: Exception) {
                running.set(false)
            }
        }.apply { name = "DS-LAN-Camera"; isDaemon = true; start() }
    }

    private fun serve(socket: Socket) {
        socket.use { client ->
            try {
                client.soTimeout = 2500
                val input = BufferedInputStream(client.getInputStream())
                val request = StringBuilder()
                while (request.length < 2048) {
                    val c = input.read()
                    if (c < 0) break
                    request.append(c.toChar())
                    if (request.endsWith("\r\n\r\n")) break
                }
                val path = request.toString().lineSequence().firstOrNull()?.split(" ")?.getOrNull(1)
                val output = BufferedOutputStream(client.getOutputStream())
                if (path == "/") {
                    val body = "DS LIVE STUDIO LAN CAMERA READY".toByteArray()
                    output.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: \${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    output.write(body)
                } else if (path == "/snapshot") {
                    val body = frameProvider()
                    if (body == null) {
                        val msg = "Camera frame not ready".toByteArray()
                        output.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: \${msg.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        output.write(msg)
                    } else {
                        output.write("HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: \${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
                        output.write(body)
                    }
                } else {
                    output.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
                output.flush()
            } catch (_: Exception) { }
        }
    }

    fun stop() {
        running.set(false)
        try { server?.close() } catch (_: Exception) { }
        acceptThread?.interrupt()
        acceptThread = null
    }
}
