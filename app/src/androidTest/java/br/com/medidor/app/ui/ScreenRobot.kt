package br.com.medidor.app.ui

import android.app.Instrumentation
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue

/** Finds and touches what is on the screen by its text, as a person would. */
internal class ScreenRobot(private val instrumentation: Instrumentation) {
    fun node(text: String) = find {
        it.text?.contains(text) == true || it.contentDescription?.contains(text) == true
    }

    private fun find(matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val root = instrumentation.uiAutomation.rootInActiveWindow ?: return null
        val pending = ArrayDeque(listOf(root))
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (matches(current)) return current
            for (index in 0 until current.childCount) current.getChild(index)?.let(pending::addLast)
        }
        return null
    }

    fun waitFor(text: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            node(text)?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("Tela esperada: $text")
    }

    /** Nodes outside the visible part of a scrolling column are not exposed to accessibility. */
    fun scrollTo(text: String) {
        repeat(6) {
            if (node(text) != null) return
            find { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            Thread.sleep(300)
        }
        waitFor(text)
    }

    fun click(text: String) {
        var target: AccessibilityNodeInfo? = waitFor(text)
        while (target != null && !target.isClickable) target = target.parent
        assertNotNull("Controle acessível: $text", target)
        assertTrue("Toque aceito: $text", target!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }

    /** Saved with the CI test reports so the layout can be reviewed without a device. */
    fun screenshot(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        Thread.sleep(500)
        val image = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(folder).mkdirs()
        File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
