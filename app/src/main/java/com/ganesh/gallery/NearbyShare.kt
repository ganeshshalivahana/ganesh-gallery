package com.ganesh.gallery

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Real phone-to-phone sharing via Nearby Connections (no server, no accounts):
 * advertise + discover while the dialog is open, tap a device, mutual accept,
 * then stream the selected photos as file payloads. Incoming files are saved
 * into Pictures/GaneshGallery. Both peers must have Ganesh Gallery installed
 * and this dialog open.
 */
object NearbyShare {
    fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.NEARBY_WIFI_DEVICES,
            Manifest.permission.BLUETOOTH_CONNECT
        )
        Build.VERSION.SDK_INT >= 31 -> arrayOf(
            Manifest.permission.BLUETOOTH_ADVERTISE,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        else -> arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_WIFI_STATE,
            Manifest.permission.CHANGE_WIFI_STATE
        )
    }

    fun hasPermissions(ctx: Context): Boolean =
        requiredPermissions().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    /** Copy a share item's bytes to a cache file the Nearby stack can read. */
    fun materialize(ctx: Context, item: MediaItem): File? {
        return try {
            val dir = File(ctx.cacheDir, "nearby").apply { mkdirs() }
            val safeName = item.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "photo.jpg" }
            val out = File(dir, safeName)
            if (item.isVault) {
                val bytes = Vault.decryptBytes(ctx, item.uri.lastPathSegment ?: return null) ?: return null
                out.writeBytes(bytes)
            } else {
                ctx.contentResolver.openInputStream(item.uri)?.use { input ->
                    out.outputStream().use { input.copyTo(it) }
                } ?: return null
            }
            if (out.exists() && out.length() > 0) out else null
        } catch (_: Exception) { null }
    }
}

@Composable
fun NearbyShareDialog(items: List<MediaItem>, onDismiss: () -> Unit) {
    val palette = LocalIosPalette.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember {
        try { Nearby.getConnectionsClient(ctx.applicationContext) } catch (_: Exception) { null }
    }
    var status by remember { mutableStateOf("Looking for nearby devices…") }
    val endpoints = remember { mutableStateListOf<Pair<String, String>>() }
    var connectedId by remember { mutableStateOf<String?>(null) }
    var sentCount by remember { mutableIntStateOf(0) }

    fun saveReceivedFile(file: File) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    val bytes = file.readBytes()
                    val rawName = file.name
                    val name = if (rawName.isBlank() || rawName.contains("payload")) "received_${System.currentTimeMillis()}.jpg" else rawName
                    saveImageBytesToMediaStore(ctx.applicationContext, bytes, name)
                } catch (_: Exception) { null }
            }
            if (saved != null) status = "Received a photo and saved it to Pictures/GaneshGallery"
        }
    }

    val payloadCallback = remember {
        object : PayloadCallback() {
            override fun onPayloadReceived(endpointId: String, payload: Payload) {
                if (payload.type == Payload.Type.FILE) {
                    val f = payload.asFile()?.asJavaFile()
                    if (f != null) saveReceivedFile(f)
                }
            }
            override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
                if (update.status == PayloadTransferUpdate.Status.SUCCESS) {
                    sentCount++
                    status = "Sent $sentCount of ${items.size} photo(s)"
                } else if (update.status == PayloadTransferUpdate.Status.FAILURE) {
                    status = "Transfer failed — check both phones stay close with screens on"
                }
            }
        }
    }

    fun sendAllFiles(endpointId: String) {
        val c = client ?: run {
            status = "Nearby unavailable on this device (Google Play services required)"
            return
        }
        scope.launch {
            status = "Connected — sending ${items.size} photo(s)…"
            withContext(Dispatchers.IO) {
                items.forEach { item ->
                    if (connectedId != endpointId) return@forEach
                    val file = NearbyShare.materialize(ctx.applicationContext, item) ?: return@forEach
                    try {
                        val payload = Payload.fromFile(file)
                        payload.setFileName(file.name)
                        c.sendPayload(endpointId, payload)
                    } catch (_: Exception) {}
                }
            }
        }
    }

    val lifecycleCallback = remember {
        object : ConnectionLifecycleCallback() {
            override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
                status = "Accepting connection…"
                client?.acceptConnection(endpointId, payloadCallback)
                    ?.addOnSuccessListener {
                        connectedId = endpointId
                        status = "Connected"
                        if (!info.isIncomingConnection) sendAllFiles(endpointId)
                    }
                    ?.addOnFailureListener { status = "Connection failed" }
            }
            override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
                if (result.status.isSuccess) {
                    connectedId = endpointId
                    status = "Connected"
                } else {
                    status = "Connection declined or failed"
                }
            }
            override fun onDisconnected(endpointId: String) {
                if (connectedId == endpointId) connectedId = null
                status = "Disconnected"
            }
        }
    }

    val discoveryCallback = remember {
        object : EndpointDiscoveryCallback() {
            override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
                if (endpoints.none { it.first == endpointId }) {
                    endpoints += endpointId to info.endpointName
                    status = "Found a device — tap to connect"
                }
            }
            override fun onEndpointLost(endpointId: String) {
                endpoints.removeAll { it.first == endpointId }
            }
        }
    }

    fun startAdvertisingAndDiscovery() {
        val c = client ?: run {
            status = "Nearby unavailable on this device (Google Play services required)"
            return
        }
        val serviceId = ctx.packageName
        try {
            c.startAdvertising(
                "Ganesh Gallery", serviceId, lifecycleCallback,
                AdvertisingOptions(Strategy.P2P_CLUSTER)
            ).addOnSuccessListener { status = "Looking for nearby devices…" }
                .addOnFailureListener { status = "Couldn't start Nearby (permissions or radio off?)" }
        } catch (_: Exception) {
            status = "Couldn't start Nearby (permissions or radio off?)"
        }
        try {
            c.startDiscovery(
                serviceId, discoveryCallback,
                DiscoveryOptions(Strategy.P2P_CLUSTER)
            ).addOnFailureListener { /* advertising-only still works for incoming */ }
        } catch (_: Exception) {}
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) startAdvertisingAndDiscovery()
        else status = "Nearby permissions are needed to find devices"
    }

    DisposableEffect(Unit) {
        onDispose {
            try { client?.stopAllEndpoints() } catch (_: Exception) {}
            try { client?.stopAdvertising() } catch (_: Exception) {}
            try { client?.stopDiscovery() } catch (_: Exception) {}
        }
    }

    LaunchedEffect(Unit) {
        if (client == null) {
            status = "Nearby unavailable on this device (Google Play services required)"
        } else if (NearbyShare.hasPermissions(ctx)) startAdvertisingAndDiscovery()
        else permLauncher.launch(NearbyShare.requiredPermissions())
    }

    GlassDialog(onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Cast, contentDescription = null, tint = palette.blue, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(10.dp))
            Text("Nearby Share", color = palette.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Sending ${items.size} photo(s). Open Nearby Share on the other phone (Ganesh Gallery → Share → Nearby) and tap its name below.",
            color = palette.textSecondary, fontSize = 13.sp
        )
        Spacer(Modifier.height(12.dp))
        if (endpoints.isEmpty()) {
            Text("No devices found yet — keep both phones close, screens on, Wi-Fi/Bluetooth on.", color = palette.textSecondary, fontSize = 14.sp)
        } else {
            endpoints.forEach { (id, name) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                        if (connectedId == null) {
                            status = "Connecting to $name…"
                            client?.requestConnection("Ganesh Gallery", id, lifecycleCallback)
                                ?.addOnFailureListener { status = "Couldn't connect to $name" }
                        }
                    }.padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Cast, contentDescription = null, tint = palette.textPrimary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(name, color = palette.textPrimary, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (connectedId == id) Text("Connected", color = palette.blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(status, color = palette.textSecondary, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        LiquidGlassPillButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
            Text("Done", color = palette.blue, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
