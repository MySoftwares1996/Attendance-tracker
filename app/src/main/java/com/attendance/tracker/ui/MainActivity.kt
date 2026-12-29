package com.attendance.tracker.ui

import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Job
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.animation.core.Animatable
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
    // Tabs in the order of the bottom bar, so swiping follows it.
    val order = remember { listOf(0, 1, 3, 4, 2) }
    val pager = rememberPagerState { order.size }
    val scope = rememberCoroutineScope()
    var switching by remember { mutableStateOf<Job?>(null) }
    /** The tab just tapped, highlighted at once while its page is being prepared. */
    var pending by remember { mutableStateOf<Int?>(null) }
    val shown = remember { Animatable(1f) }
    val tab = pending ?: order[pager.currentPage]
    LaunchedEffect(pager) { snapshotFlow { order[pager.settledPage] }.collect { UiChrome.activeTab = it } }

    // The old page stays up while the new one is being built, then the new one fades and rises in: never a blank gap.
    fun open(target: Int) {
        if (target == tab) return
        switching?.cancel()
        pending = target
        switching = scope.launch {
            try {
                if (target != 2) UiChrome.settingsPage = Page.SUMMARY
                shown.snapTo(0f)
                pager.scrollToPage(order.indexOf(target))
                withFrameNanos { }
                pending = null
                shown.animateTo(1f, tween(280, easing = Motion.ease))
            } finally {
                // Interrupted by a finger on the page: never leave the screen blank. (A newer tap takes over by itself.)
                if (switching === coroutineContext[Job]) { pending = null; withContext(NonCancellable) { shown.snapTo(1f) } }
            }
        }
    }
    fun select(target: Int) {
        if (target != tab) { open(target); return }
        // Tapping the tab you are on: back to its first page and to the top.
        if (target == 2) UiChrome.settingsPage = Page.SUMMARY
        UiChrome.reselectTick++
    }
    // A shared Google Maps location opens Setup.
    LaunchedEffect(UiChrome.sharedLink) { if (UiChrome.sharedLink != null) open(2) }
    LaunchedEffect(UiChrome.requestTab) { UiChrome.requestTab?.let { open(it); UiChrome.requestTab = null } }
    // Back from any other tab goes to Today first (like WhatsApp), then leaves the app.
    androidx.activity.compose.BackHandler(enabled = tab != 0 && !UiChrome.fullScreen) { open(0) }
    Box(Modifier.fillMaxSize().background(Soft.colors.background)) {
        HorizontalPager(
            state = pager,
            // The page follows the finger. Off while a screen holds unsaved work or an inner page.
            userScrollEnabled = !UiChrome.fullScreen && !UiChrome.swipeLocked && pending == null,
            key = { order[it] },
            modifier = (if (UiChrome.fullScreen) Modifier.fillMaxSize() else Modifier.fillMaxSize().statusBarsPadding())
                .graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * 10.dp.toPx() },
        ) { i ->
            Box(Modifier.fillMaxSize()) {
                when (order[i]) {
                    0 -> DashboardScreen(onOpenSetup = { open(2) })
                    1 -> HistoryScreen()
                    3 -> InsightsScreen(onOpenSetup = { page -> if (page == "salary") open(4) else { UiChrome.setupPage = page; open(2) } })
                    4 -> if (AppLock.locked) androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 14.dp, vertical = 40.dp)) { LockedCard("Salary") } else SalaryScreen()
                    else -> SettingsScreen()
                }
            }
        }
        if (!UiChrome.fullScreen) Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(120.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Soft.colors.background.copy(alpha = 0.96f), Soft.colors.background)))
        )
        // "Saved · Undo" slides up and away; the last message stays readable while it leaves.
        UiChrome.undo?.let { u -> LaunchedEffect(u.id) { kotlinx.coroutines.delay(6000); if (UiChrome.undo?.id == u.id) UiChrome.undo = null } }
        var lastUndo by remember { mutableStateOf<UiChrome.UndoMsg?>(null) }
        LaunchedEffect(UiChrome.undo) { UiChrome.undo?.let { lastUndo = it } }
        androidx.compose.animation.AnimatedVisibility(
            visible = UiChrome.undo != null,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(200)) + slideInVertically(Motion.glide()) { it / 2 },
            exit = fadeOut(tween(160)) + androidx.compose.animation.slideOutVertically(Motion.glide()) { it / 2 },
        ) {
            val u = UiChrome.undo ?: lastUndo ?: return@AnimatedVisibility
            Row(
                Modifier.padding(start = 22.dp, end = 22.dp, bottom = 100.dp).fillMaxWidth()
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
            enter = fadeIn(tween(220)) + slideInVertically(Motion.glide()) { it },
            exit = fadeOut(tween(160)) + androidx.compose.animation.slideOutVertically(Motion.glide()) { it },
        ) {
            // The tab labels keep a fixed size however large the text setting is, so the bar never overflows.
            val dens = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dens.density, dens.fontScale.coerceAtMost(1.15f)),
            ) { SoftNavBar(tab, { select(it) }, Modifier) }
        }
    }
}

/** Lets a screen go full screen (hides the bottom tabs, draws under the status bar). */
object UiChrome {
    var fullScreen by mutableStateOf(false)
    /** A "Saved · Undo" bar shown above the bottom tabs for a few seconds. */
    class UndoMsg(val text: String, val action: () -> Unit, val id: Long = System.nanoTime())
    /** True while a screen holds unsaved work or an inner page (salary editor, a settings page): swiping tabs would lose it. */
    val swipeLocked: Boolean get() = locks.isNotEmpty()
    private val locks = androidx.compose.runtime.mutableStateMapOf<Int, Boolean>()
    /** Each tab holds its own lock, so one screen leaving never releases another's. */
    fun lockSwipe(tab: Int, on: Boolean) { if (on) locks[tab] = true else locks.remove(tab) }
    /** The tab the pager has come to rest on. */
    var activeTab by mutableIntStateOf(0)
    /** Counts taps on the tab that is already open (glide back to the top). */
    var reselectTick by mutableIntStateOf(0)
    internal var settingsPage by mutableStateOf(Page.SUMMARY)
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
    val fg = animatedColor(if (selected) c.accent else c.textSecondary, "navFg", 220)
    // Expanding pill: the chosen tab grows to make room for its name; the others shrink to icons. Everything moves on one spring.
    val on = androidx.compose.animation.core.animateFloatAsState(if (selected) 1f else 0f, Motion.glide(), label = "navOn")
    val pill = c.accentSoft
    Box(modifier.weight(1f + 1.1f * on.value).fillMaxHeight().padding(vertical = 8.dp, horizontal = 2.dp).clip(RoundedCornerShape(27.dp))
        .drawBehind { drawRect(pill, alpha = on.value.coerceIn(0f, 1f)) }.pressScale(onClick),
        contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, label, tint = fg, modifier = Modifier.size(24.dp))
            // The name unrolls beside the icon, so the icon slides over instead of jumping.
            androidx.compose.animation.AnimatedVisibility(selected,
                enter = androidx.compose.animation.expandHorizontally(Motion.glide(), expandFrom = Alignment.Start) + fadeIn(tween(200, delayMillis = 70)),
                exit = androidx.compose.animation.shrinkHorizontally(Motion.glide(), shrinkTowards = Alignment.Start) + fadeOut(tween(90))) {
                Text(label, Modifier.padding(start = 6.dp), color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            }
        }
    }
}
