package br.com.medidor.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.data.ObjectScanStore
import br.com.medidor.app.domain.ObjectBox
import br.com.medidor.app.domain.ObjectScanInfo
import br.com.medidor.app.domain.ScanPoints
import java.io.File
import java.util.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ObjectScanUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val store by lazy { ObjectScanStore(instrumentation.targetContext) }

    @Before @After fun removeScans() = store.list().forEach { store.delete(it.id) }

    /** Three visible faces of a 60 × 40 × 30 cm box, one colour each. */
    private fun saveBox(): String {
        val random = Random(3)
        val count = 9_000
        val xyz = FloatArray(count * 3)
        val colors = IntArray(count)
        repeat(count) { i ->
            val u = random.nextFloat() - .5f
            val v = random.nextFloat()
            val (point, color) = when (i % 3) {
                0 -> floatArrayOf(u * .6f, v * .3f, .2f) to 0xFFB07A45.toInt()
                1 -> floatArrayOf(-.3f, v * .3f, u * .4f) to 0xFF8A5C32.toInt()
                else -> floatArrayOf(u * .6f, .3f, (v - .5f) * .4f) to 0xFFD8A469.toInt()
            }
            point.copyInto(xyz, i * 3)
            colors[i] = color
        }
        return store.save(ObjectScanInfo("Caixa de teste", 1_766_000_000_000,
            ObjectBox(0.0, 0.0, 0.0, .6, .4, .3, 0.0), 9, true), ScanPoints(xyz, colors))
    }

    @Test fun storeKeepsRenamesAndDeletesScans() {
        val id = saveBox()
        store.rename(id, "  Caixa azul ")
        assertEquals("Caixa azul", store.list().single().info.name)
        assertEquals(9_000, store.read(id)!!.points.size)
        store.delete(id)
        assertNull(store.read(id))
        assertTrue(store.list().isEmpty())
    }

    @Test fun savedObjectShowsItsMeasuresAndCanBeDeleted() {
        saveBox()
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            click("Scanner 3D")
            waitFor("Escanear objeto")
            waitFor("60 cm × 40 cm × 30 cm")
            screenshot("scanner-lista")
            click("Caixa de teste")
            waitFor("Comprimento")
            waitFor("60 cm")
            waitFor("Pontos 3D do objeto")
            waitFor("Exportar 3D")
            screenshot("scanner-objeto")
            scrollTo("Excluir")
            click("Excluir")
            waitFor("Excluir este objeto?")
            click("Cancelar")
            click("Ver todos")
            waitFor("Objetos salvos")
            click("Por fotos")
            waitFor("Nova sessão")
            screenshot("scanner-fotos")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun node(text: String) = find {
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

    private fun waitFor(text: String): AccessibilityNodeInfo {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (SystemClock.elapsedRealtime() < deadline) {
            node(text)?.let { return it }
            Thread.sleep(100)
        }
        throw AssertionError("Tela esperada: $text")
    }

    /** Nodes outside the visible part of a scrolling column are not exposed to accessibility. */
    private fun scrollTo(text: String) {
        repeat(6) {
            if (node(text) != null) return
            find { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            Thread.sleep(300)
        }
        waitFor(text)
    }

    private fun click(text: String) {
        var target: AccessibilityNodeInfo? = waitFor(text)
        while (target != null && !target.isClickable) target = target.parent
        assertNotNull("Controle acessível: $text", target)
        assertTrue("Toque aceito: $text", target!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }

    /** Saved with the CI test reports so the layout can be reviewed without a device. */
    private fun screenshot(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        Thread.sleep(500)
        val image = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(folder).mkdirs()
        File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
