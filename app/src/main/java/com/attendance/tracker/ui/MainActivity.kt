package com.attendance.tracker.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.update.UpdateManager
import com.attendance.tracker.permissions.PermissionStatus
import com.attendance.tracker.permissions.PermissionsManager
import com.attendance.tracker.service.TrackingService
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleShare(intent)
        setContent {
            AttendanceTheme {
                val ctx = LocalContext.current
                var perm by remember { mutableStateOf<PermissionStatus?>(null) }
                var refresh by remember { mutableIntStateOf(0) }
                var onboarded by remember { mutableStateOf(AttendanceController.settings.onboarded) }
                // Brand-new install: choose "Start fresh" or "Restore from backup" first.
                var welcome by remember { mutableStateOf(Welcome.needed(ctx)) }
                LifecycleResumeEffect(Unit) {
                    refresh++
                    onPauseOrDispose { }
                }
                LaunchedEffect(refresh) {
                    val p = PermissionsManager.status(ctx)
                    perm = p
                    autoStartTracking(p)
                }
                if (welcome) {
                    Box(Modifier.fillMaxSize().statusBarsPadding()) {
                        WelcomeScreen(onDone = {
                            welcome = false
                            onboarded = AttendanceController.settings.onboarded
                            refresh++
                        })
                    }
                } else {
                val gate = perm?.let { !it.requiredOk || !onboarded } ?: true
                AnimatedContent(
                    targetState = gate,
                    transitionSpec = { fadeIn(tween(400)) togetherWith fadeOut(tween(250)) },
                    label = "gate",
                    modifier = Modifier.fillMaxSize().background(Soft.colors.background),
                ) { showGate ->
                    if (showGate) {
                        val p = perm
                        if (p != null) {
                            Box(Modifier.statusBarsPadding()) {
                                PermissionsScreen(
                                    status = p,
                                    onChanged = { refresh++ },
                                    onContinue = {
                                        AttendanceController.settings.onboarded = true
                                        onboarded = true
                                        refresh++
                                    },
                                )
                            }
                        }
                    } else {
                        MainContent()
                    }
                }
                }
            }
        }
    }

    /** Starts tracking automatically once everything is allowed and the office is set up. */
    private fun autoStartTracking(p: PermissionStatus) {
        val s = AttendanceController.settings
        if (p.requiredOk && s.settings.value.office != null && (!s.trackingEnabled || !TrackingService.running) && !s.userPaused) {
            runCatching { TrackingService.start(this) }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** Google Maps → Share → Attendance Tracker. */
    private fun handleShare(intent: android.content.Intent?) {
        // App-icon shortcuts / "Hey Google, open start lunch on Attendance".
        intent?.getStringExtra("shortcut")?.let { raw ->
            val v = raw.lowercase()
            UiChrome.shortcut = when {
                "lunch" in v -> "lunch"; "missed" in v || "punch" in v -> "missed"
                "leave by" in v || "leaveby" in v || "when" in v -> "leaveby"; "leave" in v -> "leave"; else -> null
            }
            UiChrome.requestTab = 0
            intent.removeExtra("shortcut"); return
        }
        intent?.getStringExtra("openSetupPage")?.let { UiChrome.setupPage = it; UiChrome.requestTab = 2; intent.removeExtra("openSetupPage"); return }
        // An import file opened or shared into the app (e.g. from WhatsApp, Files or Drive).
        val stream: android.net.Uri? = when (intent?.action) {
            android.content.Intent.ACTION_VIEW -> intent.data
            android.content.Intent.ACTION_SEND -> if (android.os.Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM)
            else -> null
        }
        if (stream != null) {
            val msg = com.attendance.tracker.backup.BackupManager.importRecords(this, stream)
            android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
            UiChrome.requestTab = 1
            return
        }
        if (intent?.action != android.content.Intent.ACTION_SEND) return
        val text = intent.getStringExtra(android.content.Intent.EXTRA_TEXT) ?: return
        UiChrome.sharedTarget = null
        UiChrome.sharedLink = text
    }

    override fun onResume() {
        super.onResume()
        AttendanceController.refresh()
        lifecycleScope.launch { UpdateManager.checkIfDue(applicationContext) }
    }
}

@Composable
private fun MainContent() {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // A shared Google Maps location opens Setup.
    LaunchedEffect(UiChrome.sharedLink) { if (UiChrome.sharedLink != null) tab = 2 }
    LaunchedEffect(UiChrome.requestTab) { UiChrome.requestTab?.let { tab = it; UiChrome.requestTab = null } }
    // Tabs in the order of the bottom bar, so swiping and sliding follow it.
    val order = remember { listOf(0, 1, 3, 4, 2) }
    fun go(delta: Int) {
        val i = order.indexOf(tab)
        order.getOrNull(i + delta)?.let { tab = it }
    }
    // Back from any other tab goes to Today first (like WhatsApp), then leaves the app.
    androidx.activity.compose.BackHandler(enabled = tab != 0 && !UiChrome.fullScreen) { tab = 0 }
    Box(
        Modifier.fillMaxSize().background(Soft.colors.background).pointerInput(UiChrome.fullScreen, UiChrome.swipeLocked, tab) {
            if (UiChrome.fullScreen || UiChrome.swipeLocked) return@pointerInput
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = { if (total <= -140f) go(1) else if (total >= 140f) go(-1) },
                onDragCancel = { total = 0f },
                onHorizontalDrag = { _, dx -> total += dx },
            )
        },
    ) {
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val dir = if (order.indexOf(targetState) >= order.indexOf(initialState)) 1 else -1
                (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                    slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { dir * it / 6 }) togetherWith
                    (fadeOut(tween(160)) + slideOutHorizontally(tween(260)) { -dir * it / 8 })
            },
            label = "tabs",
            modifier = if (UiChrome.fullScreen) Modifier.fillMaxSize() else Modifier.fillMaxSize().statusBarsPadding(),
        ) { t ->
            when (t) {
                0 -> DashboardScreen(onOpenSetup = { tab = 2 })
                1 -> HistoryScreen()
                3 -> InsightsScreen(onOpenSetup = { page -> if (page == "salary") tab = 4 else { UiChrome.setupPage = page; tab = 2 } })
                4 -> if (AppLock.locked) androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 14.dp, vertical = 40.dp)) { LockedCard("Salary") } else SalaryScreen()
                else -> SettingsScreen()
            }
        }
        if (!UiChrome.fullScreen) Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(120.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Soft.colors.background.copy(alpha = 0.96f), Soft.colors.background)))
        )
        UiChrome.undo?.let { u ->
            LaunchedEffect(u.id) { kotlinx.coroutines.delay(6000); if (UiChrome.undo?.id == u.id) UiChrome.undo = null }
            Row(
                Modifier.align(Alignment.BottomCenter).padding(start = 22.dp, end = 22.dp, bottom = 100.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp)).background(Color(0xE61C1C1E)).padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(u.text, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                Text("UNDO", Modifier.clip(Soft.pillShape).pressScale { u.action(); UiChrome.undo = null }.padding(horizontal = 14.dp, vertical = 12.dp),
                    color = Color(0xFF9FB0FF), style = MaterialTheme.typography.labelLarge)
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = !UiChrome.fullScreen,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + androidx.compose.animation.slideOutVertically { it },
        ) {
            // The tab labels keep a fixed size however large the text setting is, so the bar never overflows.
            val dens = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dens.density, dens.fontScale.coerceAtMost(1.15f)),
            ) { SoftNavBar(tab, { tab = it }, Modifier) }
        }
    }
}

/** Lets a screen go full screen (hides the bottom tabs, draws under the status bar). */
object UiChrome {
    var fullScreen by mutableStateOf(false)
    /** A "Saved · Undo" bar shown above the bottom tabs for a few seconds. */
    class UndoMsg(val text: String, val action: () -> Unit, val id: Long = System.nanoTime())
    /** True while a screen holds unsaved work or an inner page (salary editor, a settings page): swiping tabs would lose it. */
    var swipeLocked by mutableStateOf(false)
    var undo by mutableStateOf<UndoMsg?>(null)
    /** A day to open in History (tapped on Today's week strip). */
    var requestDay by mutableStateOf<java.time.LocalDate?>(null)
    fun offerUndo(text: String, action: () -> Unit) { undo = UndoMsg(text, action) }
    /** Text shared into the app from Google Maps (Share → Attendance Tracker). */
    var sharedLink by mutableStateOf<String?>(null)
    /** Ask the app to switch to a bottom tab (0 Today, 1 History, 2 Setup, 3 Insights, 4 Salary). */
    var requestTab by mutableStateOf<Int?>(null)
    /** A pending app-shortcut action for Today: lunch, missed, leave, leaveby. */
    var shortcut by mutableStateOf<String?>(null)
    /** Setup page to open next ("check"), e.g. from the health notice on Today. */
    var setupPage by mutableStateOf<String?>(null)
    /** "office" or "gate" once the user picked what the shared location is for. */
    var sharedTarget by mutableStateOf<String?>(null)
}

/** Space reserved at the bottom of every screen so content clears the floating bar. */
val NavBarClearance = 104.dp

@Composable
private fun SoftNavBar(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val c = Soft.colors
    val dark = c.card.luminance() < 0.5f
    // iOS-style floating bar: a rounded, slightly see-through capsule hovering above the content.
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().height(66.dp)
                .shadow(18.dp, RoundedCornerShape(33.dp), ambientColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.14f), spotColor = Color.Black.copy(alpha = if (dark) 0.5f else 0.14f))
                .clip(RoundedCornerShape(33.dp))
                .background(c.card)
                .border(0.5.dp, c.hairline, RoundedCornerShape(33.dp))
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NavItem(rememberVectorPainter(Icons.Filled.Home), "Today", selected == 0, Modifier) { onSelect(0) }
            NavItem(rememberVectorPainter(Icons.Filled.DateRange), "History", selected == 1, Modifier) { onSelect(1) }
            NavItem(rememberVectorPainter(Icons.Filled.Star), "Insights", selected == 3, Modifier) { onSelect(3) }
            NavItem(androidx.compose.ui.res.painterResource(com.attendance.tracker.R.drawable.ic_rupee), "Salary", selected == 4, Modifier) { onSelect(4) }
            NavItem(rememberVectorPainter(Icons.Filled.Settings), "Settings", selected == 2, Modifier) { onSelect(2) }
        }
    }
}

@Composable
private fun RowScope.NavItem(icon: androidx.compose.ui.graphics.painter.Painter, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Soft.colors
    val bg = animatedColor(if (selected) c.accentSoft else Color.Transparent, "navBg")
    val fg = animatedColor(if (selected) c.accent else c.textSecondary, "navFg")
    // Expanding pill: the chosen tab grows to make room for its name; the others shrink to icons.
    val grow by androidx.compose.animation.core.animateFloatAsState(if (selected) 2.1f else 1f,
        androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 320f), label = "navGrow")
    val labelAlpha by androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0f,
        androidx.compose.animation.core.tween(if (selected) 220 else 90, delayMillis = if (selected) 80 else 0), label = "navLabel")
    Box(modifier.weight(grow).fillMaxHeight().padding(vertical = 8.dp, horizontal = 2.dp).clip(RoundedCornerShape(27.dp)).background(bg).pressScale(onClick),
        contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, label, tint = fg, modifier = Modifier.size(24.dp))
            if (labelAlpha > 0.01f) {
                Spacer(Modifier.width(6.dp))
                Text(label, color = fg.copy(alpha = labelAlpha), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            }
        }
    }
}
