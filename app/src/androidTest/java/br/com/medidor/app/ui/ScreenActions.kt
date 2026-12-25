package br.com.medidor.app.ui

import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** Finds controls by what the person sees and touches the screen with real motion events. */
internal class ScreenActions {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    fun find(text: String): AccessibilityNodeInfo? =
        nodes().firstOrNull { it.text?.toString() == text || it.contentDescription?.toString() == text }

    private fun nodes(): Sequence<AccessibilityNodeInfo> = sequence {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return@sequence
        val pending = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            yield(current)
            repeat(current.childCount) { current.getChild(it)?.let(pending::addLast) }
        }
    }

    fun node(text: String, seconds: Int = 10): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000
        while (find(text) == null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        val found = find(text)
        assertNotNull("Controle esperado: $text", found)
        return found!!.apply { refresh() }
    }

    fun gone(text: String, seconds: Int = 10) {
        val deadline = SystemClock.elapsedRealtime() + seconds * 1000
        while (find(text) != null && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        assertNull("Ainda na tela: $text", find(text))
    }

    fun bounds(text: String) = Rect().also { node(text).getBoundsInScreen(it) }

    private fun button(text: String): AccessibilityNodeInfo {
        var target: AccessibilityNodeInfo? = node(text)
        while (target != null && !target.isClickable) target = target.parent
        assertNotNull("Botão: $text", target)
        return target!!
    }

    fun isEnabled(text: String) = button(text).isEnabled

    fun click(text: String) {
        assertTrue("Toque em $text", button(text).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }

    /** Replaces the text of the only field on screen. */
    fun type(value: String) {
        val fields = nodes().filter { it.isEditable && it.isEnabled }.toList()
        assertTrue("Um campo na tela, e não ${fields.size}", fields.size == 1)
        val text = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        assertTrue("Digitar $value", fields.single().performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text))
        settle()
    }

    /** Sizes change one frame after the state that caused it. */
    fun settle() {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(300)
    }

    fun tap(x: Float, y: Float) {
        val start = SystemClock.uptimeMillis()
        touch(start, MotionEvent.ACTION_DOWN, x, y)
        SystemClock.sleep(30)
        touch(start, MotionEvent.ACTION_UP, x, y)
        instrumentation.waitForIdleSync()
    }

    /** [hold] is how long the finger waits before it moves. */
    fun drag(x: Float, y: Float, dx: Float, dy: Float, hold: Long = 0) {
        val start = SystemClock.uptimeMillis()
        touch(start, MotionEvent.ACTION_DOWN, x, y)
        SystemClock.sleep(hold)
        for (step in 1..11) {
            SystemClock.sleep(20)
            touch(start, MotionEvent.ACTION_MOVE, x + dx * step / 11, y + dy * step / 11)
        }
        SystemClock.sleep(20)
        touch(start, MotionEvent.ACTION_UP, x + dx, y + dy)
        instrumentation.waitForIdleSync()
    }

    private fun touch(start: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
    }
}
