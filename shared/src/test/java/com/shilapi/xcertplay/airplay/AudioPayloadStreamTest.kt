package com.shilapi.xcertplay.airplay

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class AudioPayloadStreamTest {
    private val key = ByteArray(32) { it.toByte() }
    private fun wire(payload: ByteArray, sample: Int): ByteArray {
        val header = ByteArray(12).apply {
            this[0] = 0x80.toByte()
            this[1] = 0x60
            for (i in 0..3) this[4 + i] = (sample ushr (24 - 8 * i)).toByte()
        }
        val nonce = AirPlayCrypto.nonce64(sample.toLong())
        return header + AirPlayCrypto.chachaSeal(key, nonce, payload, header.copyOfRange(4, 12)) + nonce.copyOfRange(4, 12)
    }

    @Test fun payloadsSurviveLaterLargerDatagramsAndBadTags() {
        val payloads = LinkedBlockingQueue<Pair<ByteArray, Int>>()
        val stream = AudioStream(key)
        val (port, _) = stream.listen(object : AudioStream.Listener {
            override val receivesPayload = true
            override val capturesPackets = false
            override fun onPayload(payload: ByteArray, sample: Int) { payloads.add(payload to sample) }
            override fun onRtp(rtp: ByteArray, sample: Int) { fail("payload path rebuilt RTP") }
            override fun onPacket(wire: ByteArray, rtp: ByteArray?, sample: Int?, error: Throwable?) {
                fail("capture is disabled")
            }
        })
        try {
            DatagramSocket().use { sender ->
                fun send(bytes: ByteArray) = sender.send(DatagramPacket(bytes, bytes.size, InetAddress.getLoopbackAddress(), port))
                send(wire(byteArrayOf(7), 1))
                val first = requireNotNull(payloads.poll(3, TimeUnit.SECONDS))
                assertEquals(1, first.second)
                // Resetting DatagramPacket.length must allow the larger packet after the small one.
                val large = ByteArray(1500) { (it % 251).toByte() }
                send(wire(large, 2))
                assertArrayEquals(large, requireNotNull(payloads.poll(3, TimeUnit.SECONDS)).first)
                send(wire(byteArrayOf(9), 3).apply { this[12] = (this[12].toInt() xor 1).toByte() })
                send(wire(byteArrayOf(11), 4))
                val recovered = requireNotNull(payloads.poll(3, TimeUnit.SECONDS))
                assertEquals(4, recovered.second)
                assertArrayEquals(byteArrayOf(11), recovered.first)
                assertArrayEquals(byteArrayOf(7), first.first)
            }
        } finally { stream.close() }
    }

    @Test fun legacyRtpAndCaptureKeepCompleteIndependentPackets() {
        val packets = LinkedBlockingQueue<Pair<ByteArray, ByteArray>>()
        val received = LinkedBlockingQueue<ByteArray>()
        val stream = AudioStream(key)
        val (port, _) = stream.listen(object : AudioStream.Listener {
            override fun onRtp(rtp: ByteArray, sample: Int) { received.add(rtp) }
            override fun onPacket(wire: ByteArray, rtp: ByteArray?, sample: Int?, error: Throwable?) {
                if (rtp != null) packets.add(wire to rtp)
            }
        })
        try {
            DatagramSocket().use { sender ->
                val plain = byteArrayOf(1, 3, 5)
                val bytes = wire(plain, 8)
                sender.send(DatagramPacket(bytes, bytes.size, InetAddress.getLoopbackAddress(), port))
                val captured = requireNotNull(packets.poll(3, TimeUnit.SECONDS))
                assertArrayEquals(bytes, captured.first)
                assertArrayEquals(bytes.copyOf(12) + plain, captured.second)
                assertArrayEquals(captured.second, received.poll(3, TimeUnit.SECONDS))
            }
        } finally { stream.close() }
    }
}
