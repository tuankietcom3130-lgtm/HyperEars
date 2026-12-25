package dev.hyperears.runtime

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import dev.hyperears.integration.EarbudIdentity
import java.util.Locale

/**
 * Builds the platform-independent identity used by the Adapter registry.
 *
 * Bluetooth class is authoritative when available. A conservative name fallback covers earbuds
 * that report an uncategorized audio class; speakers and car audio are intentionally excluded.
 */
@SuppressLint("MissingPermission")
internal fun BluetoothDevice.toEarbudIdentity(): EarbudIdentity {
    val deviceName = runCatching { name ?: alias }.getOrNull()
    val deviceClass = runCatching { bluetoothClass?.deviceClass }.getOrNull()
    return buildEarbudIdentity(
        deviceName = deviceName,
        deviceClass = deviceClass,
        address = runCatching { address }.getOrNull(),
        serviceUuids = runCatching {
            uuids.orEmpty()
                .mapTo(linkedSetOf()) { it.uuid.toString().lowercase(Locale.ROOT) }
        }.getOrDefault(emptySet()),
    )
}

/**
 * A brand name is not sufficient evidence that HyperOS owns/supports a headset.
 * Xiaomi/REDMI are admitted through the same class/name rules as every other brand.
 * The registry still handles explicitly reserved integrations (e.g. Apple AAP).
 */
internal fun buildEarbudIdentity(
    deviceName: String?,
    deviceClass: Int?,
    address: String? = null,
    serviceUuids: Set<String> = emptySet(),
): EarbudIdentity = EarbudIdentity(
    deviceName = deviceName,
    standardHeadset = deviceClass in HEADSET_DEVICE_CLASSES || isLikelyEarbudName(deviceName),
    deviceAddress = address,
    bluetoothDeviceClass = deviceClass,
    serviceUuids = serviceUuids,
)

internal fun isLikelyEarbudName(deviceName: String?): Boolean {
    val normalized = deviceName
        ?.lowercase(Locale.ROOT)
        ?.filter(Char::isLetterOrDigit)
        .orEmpty()
    if (normalized.isEmpty()) return false
    return HEADSET_NAME_MARKERS.any(normalized::contains)
}

private val HEADSET_DEVICE_CLASSES = setOf(
    BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET,
    BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE,
    BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES,
)

private val HEADSET_NAME_MARKERS = setOf(
    "tws",
    "earbud",
    "earphone",
    "headset",
    "headphone",
    "airpod",
    "airdots",
    "buds",
    "freebuds",
    "freeclip",
    "enco",
    "耳机",
    "耳麦",
)
