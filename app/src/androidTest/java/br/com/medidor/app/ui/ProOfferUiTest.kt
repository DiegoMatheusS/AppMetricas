package br.com.medidor.app.ui

import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProOfferUiTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun offerShowsPriceAndConnectsEachButton() {
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        var owned by mutableStateOf(false)
        var buyEnabled by mutableStateOf(true)
        var buys = 0
        var restores = 0
        var backs = 0
        try {
            instrumentation.runOnMainSync {
                activity.setContent { MedidorTheme {
                    ProOffer(owned = owned, price = "R$ 129,90", busy = false, pending = false, message = null,
                        buyEnabled = buyEnabled, restoreEnabled = true,
                        onBuy = { buys++ }, onRestore = { restores++ }, onBack = { backs++ })
                } }
            }
            waitFor("preço") { node("R$ 129,90") != null }
            val buy = Rect().also { button("Desbloquear o Pro").getBoundsInScreen(it) }
            val screen = Rect().also { instrumentation.uiAutomation.rootInActiveWindow.getBoundsInScreen(it) }
            assertTrue("Compra visível sem rolar: $buy em $screen", buy.height() > 0 && screen.contains(buy))

            click("Desbloquear o Pro")
            click("Restaurar compra")
            click("Voltar")
            assertEquals(listOf(1, 1, 1), listOf(buys, restores, backs))

            instrumentation.runOnMainSync { buyEnabled = false }
            waitFor("compra bloqueada") { !button("Desbloquear o Pro").isEnabled }

            instrumentation.runOnMainSync { owned = true }
            waitFor("Pro ativado") { node("PRO ATIVADO") != null }
            assertNull("Quem já tem o Pro não vê a compra", node("Desbloquear o Pro"))
            assertNull(node("R$ 129,90"))
            assertNotNull(node("Restaurar compra"))
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    private fun node(text: String): AccessibilityNodeInfo? {
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        instrumentation.uiAutomation.rootInActiveWindow?.let(pending::add)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (current.text?.contains(text) == true) return current
            for (index in 0 until current.childCount) current.getChild(index)?.let(pending::addLast)
        }
        return null
    }

    private fun button(text: String): AccessibilityNodeInfo {
        var target = node(text)?.apply { refresh() }
        while (target != null && target.className != "android.widget.Button" && !target.isClickable) target = target.parent
        return target ?: throw AssertionError("Botão esperado: $text")
    }

    private fun click(text: String) {
        assertTrue("Toque em $text", button(text).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.waitForIdleSync()
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        while (!condition() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
        assertTrue("Esperado: $what", condition())
    }
}
