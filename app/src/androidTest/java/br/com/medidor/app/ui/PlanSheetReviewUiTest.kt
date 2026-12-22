package br.com.medidor.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.data.MeasurementPreferences
import br.com.medidor.app.domain.PlanSheetGeometry
import br.com.medidor.app.domain.SheetFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The emulator has no camera, so the review of a scanned sheet starts from a generated photo. */
@RunWith(AndroidJUnit4::class)
class PlanSheetReviewUiTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Before fun showControls() {
        MeasurementPreferences(instrumentation.targetContext).controlsCollapsed = false
    }

    @Test fun draggingMovesOnlyTheNearestCornerAndButtonsStayBelowThePhoto() {
        val photo = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.LTGRAY) }
        var draft by mutableStateOf(PlanSheetDraft(photo, PlanSheetGeometry.defaultCorners, true))
        var format by mutableStateOf(SheetFormat.A4)
        var scale by mutableStateOf<Int?>(null)
        var used = 0
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        try {
            instrumentation.runOnMainSync {
                activity.setContent { MedidorTheme { Column(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        PlanSheetCorners(draft) { index, dx, dy ->
                            draft = draft.copy(corners = PlanSheetGeometry.moveCorner(draft.corners, index, dx, dy))
                        }
                    }
                    MeasurementDock("Confira a folha", "Arraste os cantos") {
                        PlanSheetActions(format, { format = it }, scale, { scale = it }, false,
                            ButtonDefaults.buttonColors(), { used++ }, {}, {})
                    }
                } } }
            }
            val view = bounds("Cantos da folha")
            assertTrue("Foto visível: $view", view.height() > 100)
            listOf("Recortar e usar", "Escanear de novo", "Usar a foto inteira sem recortar", "A4", "1:50").forEach {
                assertTrue("$it abaixo da foto", bounds(it).top >= view.bottom)
            }

            // Starts away from the handle: the nearest corner follows by the same displacement.
            val before = draft.corners
            val distance = view.height() * .2f
            drag(view.left + view.width() * .35f, view.top + view.height() * .3f, distance)
            val after = draft.corners
            assertEquals("Outros cantos não mudam", before.drop(1), after.drop(1))
            // The photo is at most as tall as the view, so the corner moves at least most of that fraction.
            assertTrue("Canto acompanha o dedo: ${before[0]} -> ${after[0]}", after[0].y - before[0].y > .12f)
            assertEquals("Só na direção do dedo", before[0].x, after[0].x, .01f)

            click("1:50"); click("A3"); click("Recortar e usar")
            assertEquals(50, scale)
            assertEquals(SheetFormat.A3, format)
            assertEquals(1, used)
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    private fun drag(x: Float, y: Float, distance: Float) {
        val start = SystemClock.uptimeMillis()
        for (step in 0..12) {
            val action = when (step) { 0 -> MotionEvent.ACTION_DOWN; 12 -> MotionEvent.ACTION_UP; else -> MotionEvent.ACTION_MOVE }
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x,
                y + distance * minOf(step, 11) / 11, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
            SystemClock.sleep(20)
        }
        instrumentation.waitForIdleSync()
    }

    private fun find(text: String): AccessibilityNodeInfo? {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return null
        val pending = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (current.text?.toString() == text || current.contentDescription?.toString() == text) return current
            repeat(current.childCount) { current.getChild(it)?.let(pending::addLast) }
        }
        return null
    }

    private fun node(text: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (find(text) == null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        val found = find(text)
        assertNotNull("Controle esperado: $text", found)
        return found!!.apply { refresh() }
    }

    private fun bounds(text: String) = Rect().also { node(text).getBoundsInScreen(it) }

    private fun click(text: String) {
        var target: AccessibilityNodeInfo? = node(text)
        while (target != null && !target.isClickable) target = target.parent
        assertTrue("Botão: $text", target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }
}
