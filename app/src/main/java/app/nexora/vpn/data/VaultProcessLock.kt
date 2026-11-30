package app.tornex.vpn.data

import kotlinx.coroutines.sync.Mutex

/**
 * Process-wide lock shared by the foreground UI and background subscription workers.
 * It prevents a worker from replacing a newer vault snapshot with an older one.
 */
object VaultProcessLock {
    val mutex = Mutex()
}
