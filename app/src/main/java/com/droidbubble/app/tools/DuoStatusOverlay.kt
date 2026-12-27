package com.droidbubble.app.tools

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.telephony.TelephonyManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * iOS-style status row for the top-right corner when the system status bar is hidden:
 * signal dots, then Wi-Fi icon (or 5G/4G/... on mobile data, nothing when offline), then battery.
 */
@Composable
fun DuoStatusOverlay(
    sizeDp: Int = 34,
    showBatteryNumber: Boolean = true,
    showNetworkIcon: Boolean = true,
    showSignalDots: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scale = (sizeDp / 34f).coerceIn(0.6f, 1.8f)

    var batteryPct by remember { mutableIntStateOf(readBatteryPercent(context)) }
    var isCharging by remember { mutableStateOf(readIsCharging(context)) }
    var isWifiConnected by remember { mutableStateOf(readWifiConnected(context)) }
    var mobileDataLabel by remember { mutableStateOf(readMobileDataLabel(context)) }
    var signalBars by remember { mutableIntStateOf(readSignalBars(context)) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_BATTERY_CHANGED -> {
                        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                        if (level >= 0) {
                            batteryPct = ((level * 100f) / scale).toInt().coerceIn(0, 100)
                        }
                        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                        isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL
                    }
                    WifiManager.WIFI_STATE_CHANGED_ACTION,
                    ConnectivityManager.CONNECTIVITY_ACTION -> {
                        isWifiConnected = readWifiConnected(context)
                        mobileDataLabel = readMobileDataLabel(context)
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            @Suppress("DEPRECATION")
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
        }
        context.registerReceiver(receiver, filter)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    var displayLabel by remember { mutableStateOf<String?>(null) }
    var dataSubId by remember { mutableIntStateOf(SubscriptionManager.getDefaultDataSubscriptionId()) }

    DisposableEffect(context, dataSubId) {
        var tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        if (SubscriptionManager.isValidSubscriptionId(dataSubId)) {
            tm = tm?.createForSubscriptionId(dataSubId)
        }
        var callback: TelephonyCallback? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val cb = object : TelephonyCallback(), TelephonyCallback.DisplayInfoListener {
                override fun onDisplayInfoChanged(info: TelephonyDisplayInfo) {
                    displayLabel = networkLabel(info)
                }
            }
            runCatching {
                tm?.registerTelephonyCallback(context.mainExecutor, cb)
                callback = cb
            }
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                callback?.let { runCatching { tm?.unregisterTelephonyCallback(it) } }
            }
            displayLabel = null
        }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            isWifiConnected = readWifiConnected(context)
            mobileDataLabel = readMobileDataLabel(context)
            signalBars = readSignalBars(context)
            dataSubId = SubscriptionManager.getDefaultDataSubscriptionId()
            delay(3000L)
        }
    }

    val batteryColor = if (!isCharging && batteryPct <= 15) Color(0xFFFF453A) else Color.White
    val dimColor = Color.White.copy(alpha = 0.35f)
    val gap = (6f * scale).dp

    Row(
        modifier = modifier.height((18f * scale).dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Signal: 5 dots (Android level 1..4 -> 2..5 dots, 0 -> none)
        if (showSignalDots) {
            val filled = if (signalBars > 0) signalBars + 1 else 0
            Canvas(Modifier.size((33f * scale).dp, (5f * scale).dp)) {
                val r = size.height / 2f
                val step = (size.width - 2f * r) / 4f
                for (i in 0..4) {
                    drawCircle(
                        color = if (i < filled) Color.White else dimColor,
                        radius = r,
                        center = Offset(r + i * step, r)
                    )
                }
            }
            Spacer(Modifier.width(gap))
        }

        // Wi-Fi icon, or mobile network type, or nothing
        if (showNetworkIcon && isWifiConnected) {
            Canvas(Modifier.size((16f * scale).dp, (12f * scale).dp)) {
                val cx = size.width / 2f
                val cy = size.height * 0.92f
                val stroke = Stroke(width = size.height * 0.2f, cap = StrokeCap.Butt)
                for (r in floatArrayOf(size.height * 0.45f, size.height * 0.79f)) {
                    drawArc(
                        color = Color.White,
                        startAngle = 225f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(cx - r, cy - r),
                        size = Size(r * 2f, r * 2f),
                        style = stroke
                    )
                }
                val dot = size.height * 0.24f
                drawArc(
                    color = Color.White,
                    startAngle = 225f,
                    sweepAngle = 90f,
                    useCenter = true,
                    topLeft = Offset(cx - dot, cy - dot),
                    size = Size(dot * 2f, dot * 2f)
                )
            }
            Spacer(Modifier.width(gap))
        } else if (showNetworkIcon && mobileDataLabel != null) {
            Text(
                text = displayLabel ?: mobileDataLabel!!,
                color = Color.White,
                fontSize = (12f * scale).sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.width(gap))
        }

        if (showBatteryNumber) {
            Text(
                text = "$batteryPct%",
                color = Color.White,
                fontSize = (12f * scale).sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Spacer(Modifier.width((3f * scale).dp))
        }

        // Battery: outline, proportional fill, bolt while charging
        Canvas(Modifier.size((27f * scale).dp, (16f * scale).dp)) {
            val u = size.width / 27f
            val line = 1.3f * u
            val top = 2f * u
            val bodyW = 24f * u
            val bodyH = 12f * u
            drawRoundRect(
                color = dimColor.copy(alpha = 0.6f),
                topLeft = Offset(line / 2f, top),
                size = Size(bodyW - line, bodyH),
                cornerRadius = CornerRadius(3.5f * u),
                style = Stroke(width = line)
            )
            drawRoundRect(
                color = dimColor.copy(alpha = 0.6f),
                topLeft = Offset(bodyW + 0.8f * u, top + 4f * u),
                size = Size(1.8f * u, 4f * u),
                cornerRadius = CornerRadius(0.9f * u)
            )
            if (isCharging) {
                val bolt = Path().apply {
                    moveTo(14f * u, 0f)
                    lineTo(7.5f * u, 9f * u)
                    lineTo(11.5f * u, 9f * u)
                    lineTo(10f * u, 16f * u)
                    lineTo(16.5f * u, 7f * u)
                    lineTo(12.5f * u, 7f * u)
                    close()
                }
                drawPath(bolt, Color.White)
            } else {
                val inset = 2.2f * u
                val fill = (bodyW - 2f * inset) * (batteryPct / 100f).coerceIn(0f, 1f)
                if (fill > 0f) {
                    drawRoundRect(
                        color = batteryColor,
                        topLeft = Offset(inset, top + inset - line / 2f),
                        size = Size(fill, bodyH - 2f * inset + line),
                        cornerRadius = CornerRadius(1.8f * u)
                    )
                }
            }
        }
    }
}

private fun networkLabel(info: TelephonyDisplayInfo): String? {
    val override = info.overrideNetworkType
    if (override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA ||
        override == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED
    ) return "5G"
    return when (info.networkType) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G"
        else -> null // fall back to readMobileDataLabel
    }
}

private fun readBatteryPercent(context: Context): Int {
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    return if (pct in 0..100) pct else 100
}

private fun readIsCharging(context: Context): Boolean {
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
    return bm?.isCharging == true
}

private fun readWifiConnected(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

private fun readMobileDataLabel(context: Context): String? {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return null

    val netType = runCatching {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            tm?.dataNetworkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
        } else {
            @Suppress("DEPRECATION")
            tm?.networkType ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
        }
    }.getOrDefault(TelephonyManager.NETWORK_TYPE_UNKNOWN)

    return when (netType) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G"
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA -> "H+"
        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_EVDO_B,
        TelephonyManager.NETWORK_TYPE_EHRPD -> "3G"
        TelephonyManager.NETWORK_TYPE_EDGE -> "E"
        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT,
        TelephonyManager.NETWORK_TYPE_GSM -> "2G"
        else -> "4G"
    }
}

private fun readSignalBars(context: Context): Int {
    return runCatching {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val level = tm.signalStrength?.level ?: 0
            level.coerceIn(0, 4)
        } else {
            val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
            if (hasPerm) 3 else 0
        }
    }.getOrDefault(0)
}
