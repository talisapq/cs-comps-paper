package com.example.chipr.net

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.ConnectionsClient
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import kotlinx.serialization.json.Json

/**
 * Real phone-to-phone transport using Google's Nearby Connections (Bluetooth + Wi-Fi, no internet,
 * no server, no accounts). The host "advertises" under the 6-digit game code; joining phones
 * "discover" and connect to the endpoint whose name equals the code they typed.
 *
 * All Nearby callbacks run on the main thread.
 */
private const val SERVICE_ID = "com.example.chipr.poker"
private const val DISCOVERY_TIMEOUT_MS = 20_000L

/** Runtime permissions to request before hosting or joining. */
object NearbyPermissions {
    fun required(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.NEARBY_WIFI_DEVICES
        )
        Build.VERSION.SDK_INT >= 31 -> arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN
        )
        else -> arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
    }
}

class NearbyNetworkFactory(context: Context) : NetworkFactory {
    private val appContext = context.applicationContext
    override fun hostTransport(): HostTransport = NearbyHostTransport(appContext)
    override fun clientTransport(playerName: String): ClientTransport = NearbyClientTransport(appContext, playerName)
}

private abstract class NearbyBase(context: Context) : Transport {
    protected val client: ConnectionsClient = Nearby.getConnectionsClient(context)
    override var listener: TransportListener? = null
    protected val peers = mutableSetOf<String>()

    private val json = Json {
        ignoreUnknownKeys = true
        classDiscriminator = "msg"
    }

    protected abstract fun onConnected(endpointId: String)
    protected open fun onConnectFailed(endpointId: String, message: String?) {}

    private val payloadCallback = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes() ?: return
            val message = try {
                json.decodeFromString(GameMessage.serializer(), bytes.decodeToString())
            } catch (e: Exception) {
                return // ignore anything that isn't one of our messages
            }
            listener?.onMessage(endpointId, message)
        }

        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {}
    }

    protected val lifecycle = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            client.acceptConnection(endpointId, payloadCallback)
        }

        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            if (result.status.isSuccess) {
                peers.add(endpointId)
                onConnected(endpointId)
            } else {
                onConnectFailed(endpointId, result.status.statusMessage)
            }
        }

        override fun onDisconnected(endpointId: String) {
            peers.remove(endpointId)
            listener?.onPeerDisconnected(endpointId)
        }
    }

    private fun encode(message: GameMessage): Payload =
        Payload.fromBytes(json.encodeToString(GameMessage.serializer(), message).encodeToByteArray())

    override fun send(peerId: String, message: GameMessage) {
        client.sendPayload(peerId, encode(message))
    }

    override fun broadcast(message: GameMessage) {
        if (peers.isEmpty()) return
        client.sendPayload(peers.toList(), encode(message))
    }

    override fun close() {
        listener = null
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        peers.clear()
    }
}

private class NearbyHostTransport(context: Context) : NearbyBase(context), HostTransport {
    override fun onConnected(endpointId: String) {
        // Nothing to do yet: the phone introduces itself with a JoinRequest message.
    }

    override fun startAdvertising(code: String, onResult: (error: String?) -> Unit) {
        val options = AdvertisingOptions.Builder().setStrategy(Strategy.P2P_STAR).build()
        client.startAdvertising(code, SERVICE_ID, lifecycle, options)
            .addOnSuccessListener { onResult(null) }
            .addOnFailureListener { onResult(it.message ?: "unknown error") }
    }
}

private class NearbyClientTransport(
    context: Context,
    private val myName: String
) : NearbyBase(context), ClientTransport {

    private val handler = Handler(Looper.getMainLooper())
    private var pending: ((String?, String?) -> Unit)? = null
    private var timeout: Runnable? = null

    /** Reports the result exactly once. */
    private fun finish(hostPeerId: String?, error: String?) {
        val callback = pending ?: return
        pending = null
        timeout?.let { handler.removeCallbacks(it) }
        client.stopDiscovery()
        callback(hostPeerId, error)
    }

    override fun connect(code: String, onResult: (hostPeerId: String?, error: String?) -> Unit) {
        pending = onResult
        var requested = false

        val discovery = object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
                if (requested || info.endpointName != code) return
                requested = true
                client.requestConnection(myName, endpointId, lifecycle)
                    .addOnFailureListener { finish(null, it.message ?: "Couldn't connect to the table.") }
            }

            override fun onEndpointLost(endpointId: String) {}
        }

        client.startDiscovery(
            SERVICE_ID, discovery,
            DiscoveryOptions.Builder().setStrategy(Strategy.P2P_STAR).build()
        ).addOnFailureListener { finish(null, it.message ?: "Couldn't start searching for tables.") }

        val timer = Runnable {
            finish(null, "No table found with code $code. Check the code, and that Bluetooth and Wi-Fi are on for both phones.")
        }
        timeout = timer
        handler.postDelayed(timer, DISCOVERY_TIMEOUT_MS)
    }

    override fun onConnected(endpointId: String) = finish(endpointId, null)

    override fun onConnectFailed(endpointId: String, message: String?) =
        finish(null, message ?: "The host didn't accept the connection.")
}
