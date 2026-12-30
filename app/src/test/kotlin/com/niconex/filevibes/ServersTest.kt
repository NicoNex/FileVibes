package com.niconex.filevibes

import org.junit.Assume.assumeNotNull
import org.junit.Test

/** Against real servers, listed in FILEVIBES_SERVERS; without it nothing runs. NFS needs a device: its client is native. */
class ServersTest {
    @Test fun roundTrip() {
        val servers = System.getenv("FILEVIBES_SERVERS")
        assumeNotNull(servers)
        checkServers(servers!!)
    }
}
