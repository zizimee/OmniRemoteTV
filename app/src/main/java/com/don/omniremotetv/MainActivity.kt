package com.don.omniremotetv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.play.core.review.ReviewManagerFactory
import kotlin.math.abs

// 시안 기반 컬러 팔레트
private val BgDeepMidnight = Color(0xFF080D1A)
private val SurfaceCardDark = Color(0xFF11192E)
private val SurfaceElevated = Color(0xFF1A2540)
private val BorderSubtle = Color(0xFF263554)
private val AccentCyan = Color(0xFF38BDF8)
private val AccentCyanGlow = Color(0xFF0EA5E9)
private val StatusGreen = Color(0xFF22C55E)
private val PowerRedBg = Color(0xFF3B1219)
private val PowerRedIcon = Color(0xFFF87171)
private val TextMuted = Color(0xFF8B9BB4)

class MainActivity : ComponentActivity() {

    private lateinit var discoveryManager: MultiProtocolDiscoveryManager
    private lateinit var remoteClient: UniversalTvClient
    private lateinit var monetizationManager: MonetizationManager
    private lateinit var telemetryLogger: TelemetryLogger

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val certManager = CertificateManager(this)
        telemetryLogger = TelemetryLogger(this)
        discoveryManager = MultiProtocolDiscoveryManager(this)
        remoteClient = UniversalTvClient(this, certManager, telemetryLogger)
        monetizationManager = MonetizationManager(this, telemetryLogger).apply { initialize() }

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = BgDeepMidnight,
                    surface = SurfaceCardDark,
                    primary = AccentCyan,
                    onBackground = Color.White,
                    onSurface = Color.White
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgDeepMidnight
                ) {
                    OmniRemoteApp(
                        discoveryManager = discoveryManager,
                        remoteClient = remoteClient,
                        monetizationManager = monetizationManager,
                        telemetryLogger = telemetryLogger
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        discoveryManager.startDiscovery()
        monetizationManager.restorePurchases()
    }

    override fun onPause() {
        super.onPause()
        discoveryManager.stopDiscovery()
    }

    override fun onDestroy() {
        super.onDestroy()
        remoteClient.disconnect()
    }
}

fun triggerInAppReviewIfEligible(activity: Activity?, context: Context) {
    if (activity == null) return
    val prefs = context.getSharedPreferences("omni_remote_prefs", Context.MODE_PRIVATE)
    val keyCount = prefs.getInt("successful_key_count", 0) + 1
    prefs.edit().putInt("successful_key_count", keyCount).apply()

    if (keyCount == 15 && !prefs.getBoolean("review_requested", false)) {
        prefs.edit().putBoolean("review_requested", true).apply()
        val manager = ReviewManagerFactory.create(context)
        manager.requestReviewFlow().addOnCompleteListener { task ->
            if (task.isSuccessful) {
                manager.launchReviewFlow(activity, task.result)
            }
        }
    }
}

@Composable
fun AdBannerFooter(isProUser: Boolean) {
    val context = LocalContext.current
    val adView = remember(isProUser) {
        if (isProUser) {
            null
        } else {
            AdView(context).apply {
                setAdSize(AdSize.BANNER)
                adUnitId = MonetizationManager.BANNER_AD_UNIT_ID
                loadAd(AdRequest.Builder().build())
            }
        }
    }

    DisposableEffect(adView) {
        onDispose {
            adView?.destroy()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF050811))
            .navigationBarsPadding()
            .padding(top = if (isProUser) 0.dp else 4.dp),
        contentAlignment = Alignment.Center
    ) {
        if (!isProUser && adView != null) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { adView }
            )
        }
    }
}

@Composable
fun OmniRemoteApp(
    discoveryManager: MultiProtocolDiscoveryManager,
    remoteClient: UniversalTvClient,
    monetizationManager: MonetizationManager,
    telemetryLogger: TelemetryLogger
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val connectionState by remoteClient.state.collectAsState()
    val discoveredTvs by discoveryManager.discoveredTvs.collectAsState()
    val isProUser by monetizationManager.isProUser.collectAsState()
    val rewardUntil by monetizationManager.rewardUnlockUntil.collectAsState()

    val hasProAccess by remember(isProUser, rewardUntil) {
        derivedStateOf { isProUser || (System.currentTimeMillis() < rewardUntil) }
    }

    val lastTv = remember { remoteClient.getLastConnectedTv() }
    var showUpgradeDialog by remember { mutableStateOf(false) }

    LaunchedEffect(connectionState) {
        if (connectionState is ConnectionState.Connected) {
            if (!monetizationManager.isFirstPairingCompleted()) {
                monetizationManager.markFirstPairingCompleted()
            } else if (activity != null) {
                monetizationManager.maybeShowSessionConnectInterstitial(activity)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0C152B), BgDeepMidnight, Color(0xFF060A14))
                )
            )
            .statusBarsPadding()
    ) {
        Box(modifier = Modifier.weight(1f)) {
            when (val state = connectionState) {
                is ConnectionState.Disconnected, is ConnectionState.Error -> {
                    DeviceDiscoveryScreen(
                        tvList = discoveredTvs,
                        lastConnectedTv = lastTv,
                        isProUser = isProUser,
                        errorMessage = (state as? ConnectionState.Error)?.message,
                        onOpenUpgrade = {
                            telemetryLogger.logEvent("paywall_open", mapOf("source" to "home_header"))
                            showUpgradeDialog = true
                        },
                        onSelectTv = { remoteClient.connectToTv(it) },
                        onRefresh = {
                            discoveryManager.stopDiscovery()
                            discoveryManager.startDiscovery()
                        }
                    )
                }
                is ConnectionState.Connecting -> {
                    StatusLoadingScreen(
                        title = "Connecting to ${state.tvName}...",
                        subtitle = state.hint
                    )
                }
                is ConnectionState.Reconnecting -> {
                    StatusLoadingScreen(
                        title = "Reconnecting to ${state.tvName}...",
                        subtitle = "Auto-recovery attempt ${state.attempt} of 4"
                    )
                }
                is ConnectionState.PairingRequired -> {
                    PairingPinScreen(
                        tv = state.tv,
                        onSubmitPin = { pin -> remoteClient.submitPairingPin(pin) },
                        onCancel = { remoteClient.disconnect() }
                    )
                }
                is ConnectionState.Connected -> {
                    RemoteControlScreen(
                        tv = state.tv,
                        hasProAccess = hasProAccess,
                        onRequirePro = {
                            telemetryLogger.logEvent("paywall_open", mapOf("source" to "feature_lock"))
                            showUpgradeDialog = true
                        },
                        onSendKey = { key ->
                            remoteClient.sendKey(key)
                            triggerInAppReviewIfEligible(activity, context)
                        },
                        onSendText = { text -> remoteClient.sendText(text) },
                        onLaunchOtt = { app -> remoteClient.launchOttApp(app) },
                        onDisconnect = { remoteClient.disconnect() }
                    )
                }
            }
        }

        AdBannerFooter(isProUser = isProUser)
    }

    if (showUpgradeDialog) {
        ProUpgradeDialog(
            monetizationManager = monetizationManager,
            onDismiss = { showUpgradeDialog = false }
        )
    }
}

@Composable
fun ProUpgradeDialog(
    monetizationManager: MonetizationManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifetimePrice by monetizationManager.lifetimePrice.collectAsState()
    val annualPrice by monetizationManager.annualPrice.collectAsState()
    val remainingUnlocks = remember { monetizationManager.getRemainingMonthlyUnlocks() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCardDark,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.WorkspacePremium, contentDescription = null, tint = Color(0xFFFBBF24))
                Spacer(modifier = Modifier.width(8.dp))
                Text("OmniRemote Pro", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "One-time purchase. No crazy $40/year subscriptions.",
                    color = AccentCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "• Remove all banner & session ads forever\n" +
                    "• Unlimited One-Touch OTT App Shortcuts\n" +
                    "• Precision Swipe Touchpad Mode\n" +
                    "• Full Samsung Tizen & LG webOS Support",
                    color = Color.LightGray,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )

                Button(
                    onClick = {
                        if (activity != null) {
                            val launched = monetizationManager.launchLifetimePurchase(activity)
                            if (!launched) {
                                Toast.makeText(context, "Store initializing... Try again in a moment.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
                        Text("Lifetime Pro — $lifetimePrice", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Pay once, own forever", color = BgDeepMidnight, fontSize = 11.sp)
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (activity != null) {
                            val launched = monetizationManager.launchAnnualPurchase(activity)
                            if (!launched) {
                                Toast.makeText(context, "Store initializing... Try again in a moment.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Annual Pass — $annualPrice", color = Color.White, fontSize = 13.sp)
                }

                TextButton(
                    onClick = {
                        if (activity != null) {
                            monetizationManager.showRewardedUnlock(
                                activity = activity,
                                onUnlocked = {
                                    Toast.makeText(context, "Pro features unlocked for 24 hours!", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                },
                                onUnavailable = { msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                }
                            )
                        }
                    },
                    enabled = remainingUnlocks > 0,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.PlayCircleOutline,
                        contentDescription = null,
                        tint = if (remainingUnlocks > 0) Color(0xFFFBBF24) else Color.Gray,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (remainingUnlocks > 0) {
                            "Watch 1 Video for 24h Free ($remainingUnlocks/3 left this month)"
                        } else {
                            "Monthly Free Trial Used (0/3 left)"
                        },
                        color = if (remainingUnlocks > 0) Color(0xFFFBBF24) else Color.Gray,
                        fontSize = 11.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                monetizationManager.restorePurchases()
                Toast.makeText(context, "Checking previous purchases...", Toast.LENGTH_SHORT).show()
            }) {
                Text("Restore", color = Color.Gray, fontSize = 12.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Later", color = Color.LightGray)
            }
        }
    )
}

@Composable
fun StatusLoadingScreen(title: String, subtitle: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            CircularProgressIndicator(color = AccentCyan)
            Spacer(modifier = Modifier.height(18.dp))
            Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(8.dp))
            Text(subtitle, color = TextMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun DeviceDiscoveryScreen(
    tvList: List<DiscoveredTv>,
    lastConnectedTv: DiscoveredTv?,
    isProUser: Boolean,
    errorMessage: String?,
    onOpenUpgrade: () -> Unit,
    onSelectTv: (DiscoveredTv) -> Unit,
    onRefresh: () -> Unit
) {
    val context = LocalContext.current
    var showManualIpDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "OmniRemote TV",
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    text = "Universal Smart TV & Streaming Controller",
                    fontSize = 12.sp,
                    color = TextMuted
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isProUser) {
                    IconButton(
                        onClick = onOpenUpgrade,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(SurfaceCardDark)
                            .border(1.dp, BorderSubtle, CircleShape)
                    ) {
                        Icon(Icons.Default.WorkspacePremium, contentDescription = "Go Pro", tint = Color(0xFFFBBF24))
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(SurfaceCardDark)
                        .border(1.dp, BorderSubtle, CircleShape)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Scan Again", tint = AccentCyan)
                }
                IconButton(
                    onClick = { showPrivacyDialog = true },
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(SurfaceCardDark)
                        .border(1.dp, BorderSubtle, CircleShape)
                ) {
                    Icon(Icons.Default.PrivacyTip, contentDescription = "Privacy Policy", tint = TextMuted)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PlatformPill("Android TV", AccentCyan)
            PlatformPill("Roku", Color(0xFFA855F7))
            PlatformPill("Samsung", Color(0xFF3B82F6))
            PlatformPill("webOS", Color(0xFFEC4899))
            PlatformPill("Fire TV", Color(0xFFF59E0B))
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (errorMessage != null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF451A1A)),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            ) {
                Text(
                    text = errorMessage,
                    color = Color(0xFFFCA5A5),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (lastConnectedTv != null) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .border(1.dp, AccentCyan.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .clickable { onSelectTv(lastConnectedTv) },
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF132644))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.History, contentDescription = null, tint = AccentCyan)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Quick Reconnect", color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(lastConnectedTv.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text("CONNECT", color = AccentCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (tvList.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(36.dp),
                        color = AccentCyan,
                        strokeWidth = 3.dp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Scanning Wi-Fi for Smart TVs...", color = Color.LightGray, fontSize = 15.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Make sure your phone and TV are connected to the same Wi-Fi network.",
                        color = Color.Gray,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(tvList) { tv ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
                            .clickable { onSelectTv(tv) },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = SurfaceCardDark)
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(16.dp)
                                .fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(tv.platform.badgeColor).copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Tv,
                                    contentDescription = null,
                                    tint = Color(tv.platform.badgeColor),
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tv.name,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Text(
                                    text = "${tv.platform.displayName} · ${tv.host}",
                                    fontSize = 12.sp,
                                    color = TextMuted
                                )
                            }
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = AccentCyan
                            )
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { showManualIpDialog = true },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            shape = RoundedCornerShape(12.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, BorderSubtle)
        ) {
            Icon(Icons.Default.Add, contentDescription = null, tint = AccentCyan)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Add TV Manually by IP", color = AccentCyan)
        }
    }

    if (showManualIpDialog) {
        var ipInput by remember { mutableStateOf("") }
        var selectedPlatform by remember { mutableStateOf(TvPlatform.ANDROID_TV) }

        AlertDialog(
            onDismissRequest = { showManualIpDialog = false },
            containerColor = SurfaceCardDark,
            title = { Text("Manual TV Connection", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = ipInput,
                        onValueChange = { ipInput = it },
                        label = { Text("TV IP Address (e.g. 192.168.1.25)") },
                        singleLine = true
                    )
                    Text("Select TV System:", fontSize = 12.sp, color = TextMuted)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        TvPlatform.entries.forEach { platform ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedPlatform = platform }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedPlatform == platform,
                                    onClick = { selectedPlatform = platform }
                                )
                                Text(platform.displayName, fontSize = 14.sp, color = Color.White)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (ipInput.isNotBlank()) {
                        showManualIpDialog = false
                        onSelectTv(
                            DiscoveredTv(
                                name = "${selectedPlatform.displayName} (${ipInput.trim()})",
                                host = ipInput.trim(),
                                port = selectedPlatform.defaultPort,
                                platform = selectedPlatform
                            )
                        )
                    }
                }) {
                    Text("Connect", color = AccentCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualIpDialog = false }) {
                    Text("Cancel", color = Color.LightGray)
                }
            }
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            containerColor = SurfaceCardDark,
            title = { Text("Privacy Policy & About", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "OmniRemote TV communicates locally over your home Wi-Fi network and never transmits your TV PIN codes, pairing tokens, or keyboard inputs to external servers.\n\n" +
                    "Third-party services (Google AdMob and Google Play Billing) may process advertising identifiers and purchase tokens under Google's Privacy Policy.\n\n" +
                    "Disclaimer: OmniRemote TV is an independent third-party universal remote app and is not affiliated with Google, Samsung, LG, Roku, Amazon, Netflix, or Disney.",
                    color = Color.LightGray,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showPrivacyDialog = false
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://policies.google.com/privacy")))
                    }
                }) {
                    Text("Google Privacy", color = AccentCyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text("Close", color = Color.LightGray)
                }
            }
        )
    }
}

@Composable
fun PlatformPill(name: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.14f))
            .border(0.5.dp, color.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(text = name, color = color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun PairingPinScreen(
    tv: DiscoveredTv,
    onSubmitPin: (String) -> Unit,
    onCancel: () -> Unit
) {
    var pinCode by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.LockOpen,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Pair with ${tv.name}",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Enter the 6-character code displayed on your TV screen.",
            fontSize = 14.sp,
            color = Color.LightGray,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))

        OutlinedTextField(
            value = pinCode,
            onValueChange = { if (it.length <= 6) pinCode = it.uppercase() },
            label = { Text("6-Digit Code (e.g. A1B2C3)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Cancel")
            }
            Button(
                onClick = { onSubmitPin(pinCode) },
                enabled = pinCode.length == 6,
                modifier = Modifier.weight(1f).height(50.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
            ) {
                Text("Pair Now", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun RemoteControlScreen(
    tv: DiscoveredTv,
    hasProAccess: Boolean,
    onRequirePro: () -> Unit,
    onSendKey: (TvKeyCode) -> Unit,
    onSendText: (String) -> Unit,
    onLaunchOtt: (OttApp) -> Unit,
    onDisconnect: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    var isTouchpadMode by remember { mutableStateOf(false) }
    var showKeyboardDialog by remember { mutableStateOf(false) }

    fun triggerHaptic() {
        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun triggerKey(key: TvKeyCode) {
        triggerHaptic()
        onSendKey(key)
    }

    fun openScreenMirroring() {
        triggerHaptic()
        try {
            context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
        } catch (e: Exception) {
            Toast.makeText(context, "Open Quick Settings > Screen Cast to mirror", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // 1. 상단 헤더: 전원 버튼 + TV 연결 상태 배지 + Pro/키보드 버튼
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { triggerKey(TvKeyCode.POWER) },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(PowerRedBg)
                    .border(1.dp, PowerRedIcon.copy(alpha = 0.45f), CircleShape)
            ) {
                Icon(Icons.Default.PowerSettingsNew, contentDescription = "Power", tint = PowerRedIcon)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onDisconnect() }
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = tv.name,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(StatusGreen)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Connected · Tap to Switch",
                        color = StatusGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!hasProAccess) {
                    IconButton(
                        onClick = {
                            triggerHaptic()
                            onRequirePro()
                        },
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(SurfaceCardDark)
                            .border(1.dp, BorderSubtle, CircleShape)
                    ) {
                        Icon(Icons.Default.WorkspacePremium, contentDescription = "Pro", tint = Color(0xFFFBBF24))
                    }
                }
                IconButton(
                    onClick = {
                        triggerHaptic()
                        showKeyboardDialog = true
                    },
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(SurfaceCardDark)
                        .border(1.dp, BorderSubtle, CircleShape)
                ) {
                    Icon(Icons.Default.Keyboard, contentDescription = "Fast Keyboard", tint = AccentCyan)
                }
            }
        }

        // 2. 모드 전환 바: Source | [ D-Pad / Touchpad ] | Cast
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallPillButton(icon = Icons.Default.Input, label = "Source") {
                triggerKey(TvKeyCode.TV_INPUT)
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(22.dp))
                    .background(SurfaceCardDark)
                    .border(1.dp, BorderSubtle, RoundedCornerShape(22.dp))
                    .padding(4.dp)
            ) {
                ModeChip("D-Pad", !isTouchpadMode) {
                    triggerHaptic()
                    isTouchpadMode = false
                }
                ModeChip(if (hasProAccess) "Touchpad" else "Touchpad ★", isTouchpadMode) {
                    triggerHaptic()
                    if (hasProAccess) {
                        isTouchpadMode = true
                    } else {
                        onRequirePro()
                    }
                }
            }

            SmallPillButton(icon = Icons.Default.Cast, label = "Cast") {
                openScreenMirroring()
            }
        }

        // 3. 시안 스타일 D-Pad 또는 레이더 터치패드 영역
        if (!isTouchpadMode) {
            DPadView(onKey = { triggerKey(it) })
        } else {
            TouchpadView(onKey = { triggerKey(it) })
        }

        // 4. 네비게이션 원형 버튼 (Back / Home / Mute)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            CircleNavButton(Icons.AutoMirrored.Filled.ArrowBack, "Back") {
                triggerKey(TvKeyCode.BACK)
            }
            CircleNavButton(Icons.Default.Home, "Home", isHighlighted = true) {
                triggerKey(TvKeyCode.HOME)
            }
            CircleNavButton(Icons.AutoMirrored.Filled.VolumeOff, "Mute") {
                triggerKey(TvKeyCode.MUTE)
            }
        }

        // 5. 볼륨 / 재생 컨트롤 / 채널 로커
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RockerControl(
                title = "VOL",
                onUp = { triggerKey(TvKeyCode.VOLUME_UP) },
                onDown = { triggerKey(TvKeyCode.VOLUME_DOWN) }
            )

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { triggerKey(TvKeyCode.MEDIA_PLAY_PAUSE) },
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(SurfaceElevated)
                        .border(1.dp, AccentCyan.copy(alpha = 0.45f), CircleShape)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Play/Pause", tint = Color.White, modifier = Modifier.size(26.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconButton(
                        onClick = { triggerKey(TvKeyCode.MEDIA_REWIND) },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(SurfaceCardDark)
                            .border(1.dp, BorderSubtle, CircleShape)
                    ) {
                        Icon(Icons.Default.FastRewind, contentDescription = "Rewind", tint = Color.LightGray, modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = { triggerKey(TvKeyCode.MEDIA_FAST_FORWARD) },
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(SurfaceCardDark)
                            .border(1.dp, BorderSubtle, CircleShape)
                    ) {
                        Icon(Icons.Default.FastForward, contentDescription = "Fast Forward", tint = Color.LightGray, modifier = Modifier.size(18.dp))
                    }
                }
            }

            RockerControl(
                title = "CH",
                onUp = { triggerKey(TvKeyCode.CHANNEL_UP) },
                onDown = { triggerKey(TvKeyCode.CHANNEL_DOWN) }
            )
        }

        // 6. 하단 OTT 원터치 단축키 Dock (로고 스타일 심볼 + 브랜드 톤)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(SurfaceCardDark)
                .border(1.dp, BorderSubtle, RoundedCornerShape(18.dp))
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OttApp.entries.forEach { app ->
                val isFreeOrUnlocked = hasProAccess || app == OttApp.YOUTUBE
                OttBrandButton(
                    app = app,
                    unlocked = isFreeOrUnlocked,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        triggerHaptic()
                        if (isFreeOrUnlocked) {
                            onLaunchOtt(app)
                        } else {
                            onRequirePro()
                        }
                    }
                )
            }
        }
    }

    if (showKeyboardDialog) {
        var textInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showKeyboardDialog = false },
            containerColor = SurfaceCardDark,
            title = { Text("Fast TV Keyboard", color = Color.White, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { textInput = it },
                    label = { Text("Type search query or password...") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSendText(textInput)
                    showKeyboardDialog = false
                }) {
                    Text("Send to TV", color = AccentCyan, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showKeyboardDialog = false }) {
                    Text("Close", color = Color.LightGray)
                }
            }
        )
    }
}

// 시안 1번: 네온 시안 글로우 + 4분할 부채꼴 D-Pad
@Composable
fun DPadView(onKey: (TvKeyCode) -> Unit) {
    Box(
        modifier = Modifier.size(230.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = size.minDimension / 2f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AccentCyan.copy(alpha = 0.22f),
                        AccentCyan.copy(alpha = 0.06f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = outerRadius
                ),
                radius = outerRadius,
                center = center
            )

            val ringInset = 10.dp.toPx()
            val arcSize = Size(size.width - ringInset * 2, size.height - ringInset * 2)
            val topLeft = Offset(ringInset, ringInset)
            val startAngles = listOf(228f, 318f, 48f, 138f)

            startAngles.forEach { startAngle ->
                drawArc(
                    brush = Brush.radialGradient(
                        colors = listOf(SurfaceElevated, SurfaceCardDark),
                        center = center,
                        radius = outerRadius
                    ),
                    startAngle = startAngle,
                    sweepAngle = 84f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = arcSize
                )
                drawArc(
                    color = AccentCyan.copy(alpha = 0.35f),
                    startAngle = startAngle,
                    sweepAngle = 84f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = 1.2.dp.toPx())
                )
            }

            drawCircle(
                color = BgDeepMidnight,
                radius = 48.dp.toPx(),
                center = center
            )
        }

        IconButton(
            onClick = { onKey(TvKeyCode.DPAD_UP) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 14.dp)
                .size(54.dp)
        ) {
            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Up", tint = Color.White, modifier = Modifier.size(32.dp))
        }

        IconButton(
            onClick = { onKey(TvKeyCode.DPAD_DOWN) },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 14.dp)
                .size(54.dp)
        ) {
            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Down", tint = Color.White, modifier = Modifier.size(32.dp))
        }

        IconButton(
            onClick = { onKey(TvKeyCode.DPAD_LEFT) },
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 14.dp)
                .size(54.dp)
        ) {
            Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "Left", tint = Color.White, modifier = Modifier.size(32.dp))
        }

        IconButton(
            onClick = { onKey(TvKeyCode.DPAD_RIGHT) },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp)
                .size(54.dp)
        ) {
            Icon(Icons.Default.KeyboardArrowRight, contentDescription = "Right", tint = Color.White, modifier = Modifier.size(32.dp))
        }

        Box(
            modifier = Modifier
                .size(82.dp)
                .shadow(12.dp, CircleShape, ambientColor = AccentCyan, spotColor = AccentCyan)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF1E3A5F), SurfaceCardDark)
                    )
                )
                .border(2.dp, AccentCyan, CircleShape)
                .clickable { onKey(TvKeyCode.DPAD_CENTER) },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "OK",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                letterSpacing = 1.sp
            )
        }
    }
}

// 시안 2번: 동심원 레이더 링 + 십자선 + 네온 방향 도트 터치패드
@Composable
fun TouchpadView(onKey: (TvKeyCode) -> Unit) {
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var touchPoint by remember { mutableStateOf<Offset?>(null) }
    val threshold = 65f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(230.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF152542), SurfaceCardDark)
                )
            )
            .border(1.2.dp, AccentCyan.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onKey(TvKeyCode.DPAD_CENTER) }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset -> touchPoint = offset },
                    onDragEnd = {
                        dragX = 0f
                        dragY = 0f
                        touchPoint = null
                    },
                    onDragCancel = {
                        dragX = 0f
                        dragY = 0f
                        touchPoint = null
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        touchPoint = change.position
                        dragX += dragAmount.x
                        dragY += dragAmount.y

                        if (abs(dragX) > threshold || abs(dragY) > threshold) {
                            if (abs(dragX) > abs(dragY)) {
                                if (dragX > 0) onKey(TvKeyCode.DPAD_RIGHT) else onKey(TvKeyCode.DPAD_LEFT)
                            } else {
                                if (dragY > 0) onKey(TvKeyCode.DPAD_DOWN) else onKey(TvKeyCode.DPAD_UP)
                            }
                            dragX = 0f
                            dragY = 0f
                        }
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val center = Offset(cx, cy)

            val gridColor = AccentCyan.copy(alpha = 0.12f)
            drawLine(gridColor, Offset(cx, 16.dp.toPx()), Offset(cx, size.height - 16.dp.toPx()), 1.dp.toPx())
            drawLine(gridColor, Offset(24.dp.toPx(), cy), Offset(size.width - 24.dp.toPx(), cy), 1.dp.toPx())

            val radii = listOf(30.dp.toPx(), 62.dp.toPx(), 94.dp.toPx())
            radii.forEachIndexed { idx, r ->
                drawCircle(
                    color = AccentCyan.copy(alpha = if (idx == 0) 0.38f else 0.18f),
                    radius = r,
                    center = center,
                    style = Stroke(width = if (idx == 0) 1.5.dp.toPx() else 1.dp.toPx())
                )
            }

            val padX = 28.dp.toPx()
            val padY = 26.dp.toPx()
            val crossArm = 8.dp.toPx()
            val corners = listOf(
                Offset(padX, padY),
                Offset(size.width - padX, padY),
                Offset(padX, size.height - padY),
                Offset(size.width - padX, size.height - padY)
            )
            corners.forEach { pt ->
                drawLine(AccentCyan.copy(alpha = 0.35f), Offset(pt.x - crossArm, pt.y), Offset(pt.x + crossArm, pt.y), 1.2.dp.toPx())
                drawLine(AccentCyan.copy(alpha = 0.35f), Offset(pt.x, pt.y - crossArm), Offset(pt.x, pt.y + crossArm), 1.2.dp.toPx())
            }

            val dotOffsets = listOf(
                Offset(cx, cy - 46.dp.toPx()),
                Offset(cx, cy - 76.dp.toPx()),
                Offset(cx, cy + 46.dp.toPx()),
                Offset(cx, cy + 76.dp.toPx()),
                Offset(cx - 54.dp.toPx(), cy),
                Offset(cx - 88.dp.toPx(), cy),
                Offset(cx + 54.dp.toPx(), cy),
                Offset(cx + 88.dp.toPx(), cy)
            )
            dotOffsets.forEach { d ->
                drawCircle(color = AccentCyan.copy(alpha = 0.75f), radius = 2.5.dp.toPx(), center = d)
            }

            touchPoint?.let { finger ->
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(AccentCyan.copy(alpha = 0.55f), Color.Transparent),
                        center = finger,
                        radius = 34.dp.toPx()
                    ),
                    radius = 34.dp.toPx(),
                    center = finger
                )
                drawCircle(color = Color.White, radius = 5.dp.toPx(), center = finger)
            }
        }

        Icon(
            Icons.Default.KeyboardArrowUp,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(24.dp)
        )
        Icon(
            Icons.Default.KeyboardArrowDown,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp).size(24.dp)
        )
        Icon(
            Icons.Default.KeyboardArrowLeft,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 14.dp).size(24.dp)
        )
        Icon(
            Icons.Default.KeyboardArrowRight,
            contentDescription = null,
            tint = AccentCyan,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(24.dp)
        )

        Text(
            text = "SWIPE · TAP TO CLICK",
            color = AccentCyan.copy(alpha = 0.65f),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 10.dp)
        )
    }
}

@Composable
fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) AccentCyan else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) BgDeepMidnight else TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun SmallPillButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(SurfaceCardDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = label, tint = AccentCyan, modifier = Modifier.size(15.dp))
        Spacer(modifier = Modifier.width(5.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun CircleNavButton(icon: ImageVector, label: String, isHighlighted: Boolean = false, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(CircleShape)
                .background(if (isHighlighted) SurfaceElevated else SurfaceCardDark)
                .border(
                    width = 1.dp,
                    color = if (isHighlighted) AccentCyan else BorderSubtle,
                    shape = CircleShape
                )
                .clickable { onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (isHighlighted) AccentCyan else Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(label, color = TextMuted, fontSize = 10.sp)
    }
}

@Composable
fun RockerControl(title: String, onUp: () -> Unit, onDown: () -> Unit) {
    Column(
        modifier = Modifier
            .width(64.dp)
            .height(126.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(SurfaceCardDark)
            .border(1.dp, BorderSubtle, RoundedCornerShape(32.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onUp, modifier = Modifier.padding(top = 2.dp)) {
            Icon(Icons.Default.Add, contentDescription = "$title Up", tint = Color.White)
        }
        Text(title, color = AccentCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        IconButton(onClick = onDown, modifier = Modifier.padding(bottom = 2.dp)) {
            Icon(Icons.Default.Remove, contentDescription = "$title Down", tint = Color.White)
        }
    }
}

@Composable
private fun OttBrandButton(
    app: OttApp,
    unlocked: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val style = remember(app) { ottBrandStyle(app) }

    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(style.containerBrush)
            .border(1.dp, style.borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            OttMarkIcon(app = app, modifier = Modifier.size(16.dp))
            Text(
                text = if (unlocked) style.shortLabel else "${style.shortLabel} ★",
                color = style.textColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private data class OttStyle(
    val shortLabel: String,
    val containerBrush: Brush,
    val borderColor: Color,
    val textColor: Color
)

private fun ottBrandStyle(app: OttApp): OttStyle = when (app.name) {
    "NETFLIX" -> OttStyle(
        shortLabel = "N",
        containerBrush = Brush.verticalGradient(listOf(Color(0xFF2A090D), Color(0xFF140406))),
        borderColor = Color(0xFFE50914).copy(alpha = 0.75f),
        textColor = Color(0xFFFF4D56)
    )
    "YOUTUBE" -> OttStyle(
        shortLabel = "YT",
        containerBrush = Brush.verticalGradient(listOf(Color(0xFF2B0B0B), Color(0xFF140505))),
        borderColor = Color(0xFFFF0033).copy(alpha = 0.75f),
        textColor = Color.White
    )
    "PRIME", "PRIME_VIDEO" -> OttStyle(
        shortLabel = "Prime",
        containerBrush = Brush.verticalGradient(listOf(Color(0xFF092336), Color(0xFF05121D))),
        borderColor = Color(0xFF00A8E1).copy(alpha = 0.8f),
        textColor = Color(0xFF56CCF2)
    )
    else -> OttStyle(
        shortLabel = "Disney+",
        containerBrush = Brush.horizontalGradient(listOf(Color(0xFF0B1945), Color(0xFF172C6E))),
        borderColor = Color(0xFF60A5FA).copy(alpha = 0.75f),
        textColor = Color.White
    )
}

@Composable
private fun OttMarkIcon(app: OttApp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        when (app.name) {
            "NETFLIX" -> {
                val barW = w * 0.24f
                drawRect(Color(0xFFE50914), Offset(w * 0.14f, h * 0.12f), Size(barW, h * 0.76f))
                drawRect(Color(0xFFE50914), Offset(w * 0.62f, h * 0.12f), Size(barW, h * 0.76f))
                drawLine(
                    color = Color(0xFFFF3B47),
                    start = Offset(w * 0.26f, h * 0.14f),
                    end = Offset(w * 0.74f, h * 0.86f),
                    strokeWidth = barW * 0.95f,
                    cap = StrokeCap.Butt
                )
            }
            "YOUTUBE" -> {
                drawRoundRect(
                    color = Color(0xFFFF0033),
                    topLeft = Offset(0f, h * 0.16f),
                    size = Size(w, h * 0.68f),
                    cornerRadius = CornerRadius(h * 0.22f, h * 0.22f)
                )
                val path = Path().apply {
                    moveTo(w * 0.40f, h * 0.33f)
                    lineTo(w * 0.68f, h * 0.50f)
                    lineTo(w * 0.40f, h * 0.67f)
                    close()
                }
                drawPath(path, color = Color.White)
            }
            "PRIME", "PRIME_VIDEO" -> {
                drawArc(
                    color = Color(0xFF00A8E1),
                    startAngle = 22f,
                    sweepAngle = 136f,
                    useCenter = false,
                    topLeft = Offset(w * 0.08f, h * 0.28f),
                    size = Size(w * 0.84f, h * 0.58f),
                    style = Stroke(width = h * 0.14f, cap = StrokeCap.Round)
                )
            }
            else -> {
                drawArc(
                    color = Color(0xFF93C5FD),
                    startAngle = 195f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.08f, h * 0.36f),
                    size = Size(w * 0.84f, h * 0.48f),
                    style = Stroke(width = h * 0.13f, cap = StrokeCap.Round)
                )
                drawCircle(Color.White, radius = w * 0.11f, center = Offset(w * 0.5f, h * 0.26f))
            }
        }
    }
}
