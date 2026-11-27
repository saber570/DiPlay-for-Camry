package com.shilapi.xcertplay.media

import com.shilapi.xcertplay.pioneer.PioneerDiagnostics
import com.shilapi.xcertplay.pioneer.PioneerWiredSession
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class VideoDiagnosticsLifecycleTest {
    @Test fun debugToggleCreatesAndRetiresProbeWithinTheSameConnection() {
        val session = PioneerWiredSession.begin(PioneerWiredSession.Backend.WIRELESS, true)
        PioneerDiagnostics.enabled = false
        val sink = AndroidMediaSink()
        try {
            val decoder = sink.javaClass.getDeclaredMethod("videoDecoder", Int::class.javaPrimitiveType)
                .apply { isAccessible = true }.invoke(sink, 110)
            val type = decoder.javaClass
            fun field(name: String) = type.getDeclaredField(name).apply { isAccessible = true }.get(decoder)
            fun awaitState(predicate: () -> Boolean) {
                val until = System.nanoTime() + 3_000_000_000L
                while (!predicate() && System.nanoTime() < until) Thread.sleep(5)
                assertTrue(predicate())
            }
            assertNull(field("interactionProbe"))
            assertNull(field("frameCallbackThread"))
            PioneerDiagnostics.enabled = true
            awaitState { field("interactionProbe") != null }
            val firstThread = field("frameCallbackThread") as Thread
            assertTrue(firstThread.isAlive)
            PioneerDiagnostics.enabled = false
            awaitState { field("interactionProbe") == null && field("frameCallbackThread") == null }
            firstThread.join(3000)
            assertFalse(firstThread.isAlive)
            PioneerDiagnostics.enabled = true
            awaitState { field("interactionProbe") != null }
            assertNotSame(firstThread, field("frameCallbackThread"))
        } finally {
            sink.close()
            PioneerDiagnostics.enabled = false
            session.close()
        }
    }
}
