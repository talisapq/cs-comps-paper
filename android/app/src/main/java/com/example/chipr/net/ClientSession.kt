package com.example.chipr.net

import com.example.chipr.engine.TableState

class ClientSession(
    private val transport: Transport,
    private val hostPeerId: String,
    val myPlayerId: String,
    private val name: String,
    private val avatar: String,
    private val onJoined: () -> Unit,
    private val onJoinRejected: (String) -> Unit,
    private val onState: (TableState) -> Unit,
    private val onRejected: (String) -> Unit,
    private val onHostLost: () -> Unit,
    private val onCashedOut: (Long) -> Unit = {}
) : TransportListener {
    init {
        transport.listener = this
    }

    fun join() = transport.send(hostPeerId, JoinRequest(myPlayerId, name, avatar))

    fun request(message: GameMessage) = transport.send(hostPeerId, message)

    fun close() = transport.close()

    override fun onMessage(peerId: String, message: GameMessage) {
        if (peerId != hostPeerId) return
        when (message) {
            is JoinAccepted -> onJoined()
            is JoinRejected -> onJoinRejected(message.reason)
            is StateUpdate -> onState(message.table)
            is RequestRejected -> onRejected(message.message)
            is CashedOut -> onCashedOut(message.cents)
            else -> Unit
        }
    }

    override fun onPeerDisconnected(peerId: String) {
        if (peerId == hostPeerId) onHostLost()
    }
}
