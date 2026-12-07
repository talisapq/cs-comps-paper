package com.example.chipr.net

/**
 * The only thing the game logic knows about "the network".
 * Real phones use NearbyTransport (Bluetooth / Wi-Fi, no internet needed); tests use an in-memory fake.
 * All callbacks arrive on the main thread, so no locking is needed.
 */
interface Transport {
    var listener: TransportListener?
    /** Send to one connected phone. */
    fun send(peerId: String, message: GameMessage)
    /** Host only: send to every connected phone. */
    fun broadcast(message: GameMessage)
    fun close()
}

interface TransportListener {
    fun onMessage(peerId: String, message: GameMessage)
    fun onPeerDisconnected(peerId: String)
}

/** Host phone: makes the table discoverable under the 6-digit game code. */
interface HostTransport : Transport {
    /** [onResult] gets null on success, or an error message. */
    fun startAdvertising(code: String, onResult: (error: String?) -> Unit)
}

/** Joining phone: searches for the table with this code and connects to it. */
interface ClientTransport : Transport {
    /** [onResult] gets (hostPeerId, null) on success or (null, errorMessage). */
    fun connect(code: String, onResult: (hostPeerId: String?, error: String?) -> Unit)
}

interface NetworkFactory {
    fun hostTransport(): HostTransport
    fun clientTransport(playerName: String): ClientTransport
}

/** No networking at all: used by unit tests and as a fallback. */
class LocalHostTransport : HostTransport {
    override var listener: TransportListener? = null
    override fun send(peerId: String, message: GameMessage) {}
    override fun broadcast(message: GameMessage) {}
    override fun close() {}
    override fun startAdvertising(code: String, onResult: (error: String?) -> Unit) = onResult(null)
}
