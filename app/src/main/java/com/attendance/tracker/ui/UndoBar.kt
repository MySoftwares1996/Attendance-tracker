package com.attendance.tracker.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.attendance.tracker.AttendanceController
import com.attendance.tracker.data.AttendanceEvent

/** The 5-second "… Undo" bar shown after an action, so a slip of the finger is one tap to take back. */
object UndoBus {
    data class Item(val id: Long, val message: String, val undo: () -> Unit)

    var current by mutableStateOf<Item?>(null)
        private set

    fun show(message: String, undo: () -> Unit) { current = Item(System.nanoTime(), message, undo) }
    fun dismiss(item: Item) { if (current?.id == item.id) current = null }
}

/** App actions that offer Undo. Each does the action, then shows the bar. */
object Undoable {
    private fun clock(ms: Long) = AttendanceController.clock(ms)

    /** Returns an error message, or null when lunch started. */
    fun startLunch(): String? {
        val at = System.currentTimeMillis()
        val err = AttendanceController.startLunch(at)
        if (err == null) UndoBus.show("Lunch started at ${clock(at)}") { AttendanceController.undoStartLunch(at) }
        return err
    }

    fun endLunch() {
        val l = AttendanceController.settings.lunch
        if (!l.active) return
        val at = System.currentTimeMillis()
        AttendanceController.endLunch(at)
        val mins = (at - l.startedAtMs) / 60_000
        UndoBus.show("Lunch ended after $mins min") { AttendanceController.undoEndLunch(l.startedAtMs, at) }
    }

    fun addPunch(isIn: Boolean, at: Long, reason: String) {
        val id = AttendanceController.addManualPunch(isIn, at, reason)
        UndoBus.show("${if (isIn) "IN" else "OUT"} added at ${clock(at)}") { AttendanceController.undoManualPunch(id, isIn, at) }
    }

    fun editPunch(e: AttendanceEvent, at: Long, reason: String) {
        AttendanceController.editPunch(e, at, reason)
        UndoBus.show("${if (e.type == com.attendance.tracker.data.EventType.CHECK_IN) "IN" else "OUT"} moved to ${clock(at)}") {
            AttendanceController.undoEditPunch(e)
        }
    }

    /** The ✕ on a punch you added by hand: gone at once, with Undo for 5 seconds. */
    fun deleteManual(e: AttendanceEvent) {
        AttendanceController.deleteManualPunch(e)
        UndoBus.show("${if (e.type == com.attendance.tracker.data.EventType.CHECK_IN) "IN" else "OUT"} at ${clock(e.timeMs)} removed") {
            AttendanceController.restorePunch(e)
        }
    }

    fun removePunch(e: AttendanceEvent, reason: String) {
        AttendanceController.removePunch(e, reason)
        UndoBus.show("${if (e.type == com.attendance.tracker.data.EventType.CHECK_IN) "IN" else "OUT"} at ${clock(e.timeMs)} removed") {
            AttendanceController.restorePunch(e)
        }
    }
}

private const val UNDO_MS = 5_000

@Composable
fun UndoBarHost(modifier: Modifier = Modifier) {
    val item = UndoBus.current
    val last = remember { arrayOfNulls<UndoBus.Item>(1) }
    if (item != null) last[0] = item
    AnimatedVisibility(item != null, modifier, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut() + slideOutVertically { it / 2 }) {
        val cur = last[0] ?: return@AnimatedVisibility
        val progress = remember(cur.id) { Animatable(1f) }
        LaunchedEffect(cur.id) {
            progress.animateTo(0f, tween(UNDO_MS, easing = LinearEasing))
            UndoBus.dismiss(cur)
        }
        val ink = MaterialTheme.colorScheme.inverseOnSurface
        val action = MaterialTheme.colorScheme.inversePrimary
        Box(
            Modifier.navigationBarsPadding().padding(horizontal = 18.dp).fillMaxWidth()
                .shadow(12.dp, RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.inverseSurface),
        ) {
            Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(cur.message, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("UNDO", Modifier.clip(RoundedCornerShape(12.dp)).pressScale {
                    UndoBus.dismiss(cur)
                    runCatching { cur.undo() }
                }.padding(horizontal = 14.dp, vertical = 12.dp), color = action, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.value).height(3.dp).background(action))
        }
    }
}
