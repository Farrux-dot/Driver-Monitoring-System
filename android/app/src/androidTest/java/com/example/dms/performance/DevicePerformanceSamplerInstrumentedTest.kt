package com.example.dms.performance

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicePerformanceSamplerInstrumentedTest {
    @Test
    fun samplesProcessAndDeviceDiagnosticsWithoutPermissions() {
        val sampler = DevicePerformanceSampler(
            context = ApplicationProvider.getApplicationContext(),
            sampleIntervalMs = 1,
        )

        val sample = sampler.sampleIfDue()

        assertTrue(sample.sequence == 1L)
        assertTrue(sample.totalPssMb != null && sample.totalPssMb > 0.0)
        assertTrue(sample.nativeHeapMb != null && sample.nativeHeapMb >= 0.0)
        assertTrue(sample.batteryPercent == null || sample.batteryPercent in 0..100)
        assertTrue(sample.thermalStatus.isNotBlank())
    }
}
