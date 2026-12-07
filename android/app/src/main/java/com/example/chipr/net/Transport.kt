package com.example.chipr.net

interface Transport {
    var listener: TransportListener?
    fun send(peerId: String, message: GameMessage)
    fun broadcast(message: GameMessage)
    fun close()
}

interface TransportListener {
    fun onMessage(peerId: String, message: GameMessage)
    fun onPeerDisconnected(peerId: String)
}

interface HostTransport : Transport {
    fun startAdvertising(code: String, onResult: (error: String?) -> Unit)
}

interface ClientTransport : Transport {
    fun connect(code: String, onResult: (hostPeerId: String?, error: String?) -> Unit)
}

interface NetworkFactory {
    fun hostTransport(): HostTransport
    fun clientTransport(playerName: String): ClientTransport
}

class LocalHostTransport : HostTransport {
    override var listener: TransportListener? = null
    override fun send(peerId: String, message: GameMessage) {}
    override fun broadcast(message: GameMessage) {}
    override fun close() {}
    override fun startAdvertising(code: String, onResult: (error: String?) -> Unit) = onResult(null)
}
