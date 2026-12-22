package br.com.medidor.app.ui

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.data.ObjectScanStore
import br.com.medidor.app.domain.ObjectBox
import br.com.medidor.app.domain.ObjectScanInfo
import br.com.medidor.app.domain.ScanPoints
import java.util.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ObjectScanUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = ScreenRobot(instrumentation)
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
            screen.click("Scanner 3D")
            screen.waitFor("Escanear objeto")
            screen.waitFor("60 cm × 40 cm × 30 cm")
            screen.screenshot("scanner-lista")
            screen.click("Caixa de teste")
            screen.waitFor("Comprimento")
            screen.waitFor("60 cm")
            screen.waitFor("Pontos 3D do objeto")
            screen.waitFor("Exportar 3D")
            screen.screenshot("scanner-objeto")
            screen.scrollTo("Excluir")
            screen.click("Excluir")
            screen.waitFor("Excluir este objeto?")
            screen.click("Cancelar")
            screen.click("Ver todos")
            screen.waitFor("Objetos salvos")
            screen.click("Por fotos")
            screen.waitFor("Nova sessão")
            screen.screenshot("scanner-fotos")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
