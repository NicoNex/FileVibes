package com.niconex.filevibes

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeNotNull
import org.junit.Test

/** [checkServers] on Android, with its own crypto and the native NFS client: pass the list as "-e servers". */
class DeviceServersTest {
    @Test fun roundTrip() {
        val servers = InstrumentationRegistry.getArguments().getString("servers")
        assumeNotNull(servers)
        checkServers(servers!!)
    }
}
