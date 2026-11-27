package com.shilapi.xcertplay.hud

import org.junit.Assert.*
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import org.robolectric.Shadows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A generic Android tablet must never retry a BYD-only service that is absent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE)
class BydHudBridgeTest {
    @Test fun capabilitiesComeFromInstalledServicesAndPackages() {
        val app = RuntimeEnvironment.getApplication()
        assertFalse(BydHudBridge.available(app))
        assertFalse(BydClusterBridge.available(app))
        // Cluster support is discovered independently of the HUD gateway.
        Shadows.shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "com.byd.amapservice" })
        assertTrue(BydClusterBridge.available(app))
        assertFalse(BydHudBridge.available(app))
        Shadows.shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = "com.ts.car.someip.service"
            services = arrayOf(ServiceInfo().apply {
                packageName = "com.ts.car.someip.service"
                name = "com.ts.car.someip.service.manager.SomeIpServerService"
            })
        })
        assertTrue(BydHudBridge.available(app))
    }

    @Test fun noBydGatewayDoesNotStartPeriodicRetry() {
        val bridge = BydHudBridge
        bridge.initialize(RuntimeEnvironment.getApplication())

        val retryStarted = bridge.javaClass.getDeclaredField("senderStarted")
            .apply { isAccessible = true }
            .getBoolean(bridge)
        assertFalse("No BYD gateway: retry loop must not start", retryStarted)
    }
}
