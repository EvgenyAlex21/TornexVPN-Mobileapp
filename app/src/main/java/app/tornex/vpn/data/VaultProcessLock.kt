package app.tornex.vpn.data

import kotlinx.coroutines.sync.Mutex

object VaultProcessLock {
    val mutex = Mutex()
}
