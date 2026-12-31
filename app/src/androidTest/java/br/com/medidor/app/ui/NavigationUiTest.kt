package br.com.medidor.app.ui

import android.content.Intent
import android.os.ParcelFileDescriptor
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationUiTest {
    /** These tests exercise the tool buttons, so start with the camera controls visible. */
    @Before fun showCameraControls() {
        br.com.medidor.app.data.MeasurementPreferences(
            InstrumentationRegistry.getInstrumentation().targetContext).controlsCollapsed = false
    }

    @Test fun toolsCameraAndBackUseTheSameNavigationHistory() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val permission = instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${context.packageName} android.permission.CAMERA")
        ParcelFileDescriptor.AutoCloseInputStream(permission).use { it.readBytes() }
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            waitForText("Ajustes")
            clickText("Ajustes")
            waitForText("Ferramentas e ajustes")
            clickText("Régua pela câmera")
            waitForText("Régua e área")
            waitForText("Marcar pontos")
            waitForText("Abrir fotografia")
            val bounds = android.graphics.Rect()
            node("Marcar pontos")!!.getBoundsInScreen(bounds)
            assertTrue("Botão de pontos visível na câmera",bounds.width() > 0 && bounds.height() > 0)
            val camera = android.graphics.Rect().also { node("Visor livre da câmera")!!.getBoundsInScreen(it) }
            val labels = listOf("Voltar", "Medir distância", "Medir área", "Medir automaticamente no ambiente",
                "Marcar pontos na foto com referência", "Mais opções da câmera")
            val buttons = labels.map { label -> android.graphics.Rect().also { node(label)!!.getBoundsInScreen(it) } }
            assertTrue("Câmera ocupa a parte superior",camera.height() > 200 && camera.top < buttons.minOf { it.top })
            buttons.forEach { button ->
                assertTrue("Controles ficam inteiramente abaixo da câmera: $button, visor $camera",button.top >= camera.bottom)
                assertTrue("Alturas padronizadas",kotlin.math.abs(button.height()-buttons.first().height()) <= 2)
                assertTrue("Larguras padronizadas",kotlin.math.abs(button.width()-buttons.first().width()) <= 2)
            }
            clickText("Alternar botões de medição")
            waitUntilGone("Marcar pontos na foto com referência")
            val enlarged = android.graphics.Rect().also { node("Visor livre da câmera")!!.getBoundsInScreen(it) }
            assertTrue("Esconder botões amplia a câmera: $camera -> $enlarged",enlarged.height() > camera.height() + 100)
            clickText("Alternar botões de medição")
            waitForText("Marcar pontos na foto com referência")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            waitForText("Ferramentas e ajustes")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            waitForText("Ajustes")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun architectKeepsCameraAboveButtonsThatCanBeHidden() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val permission = instrumentation.uiAutomation.executeShellCommand(
            "pm grant ${context.packageName} android.permission.CAMERA")
        ParcelFileDescriptor.AutoCloseInputStream(permission).use { it.readBytes() }
        val activity = instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            waitForText("Arquiteto")
            clickText("Arquiteto")
            waitForText("Abrir editor de plantas")
            val camera = bounds("Visor da planta")
            val labels = listOf("Escanear planta", "Abrir da galeria", "Voltar", "Sobrepor a maquete no papel em AR",
                "Abrir editor de plantas", "Alternar botões de medição")
            labels.forEach { label ->
                val button = bounds(label)
                assertTrue("$label fica visível abaixo da câmera: $button, visor $camera",
                    button.height() > 0 && button.width() > 0 && button.top >= camera.bottom)
            }
            screenshot("arquiteto-botoes")
            clickText("Alternar botões de medição")
            waitUntilGone("Abrir editor de plantas")
            val enlarged = bounds("Visor da planta")
            assertTrue("Esconder botões amplia a câmera: $camera -> $enlarged",
                enlarged.height() > camera.height() + 100)
            listOf("Escanear planta", "Abrir da galeria").forEach { label ->
                val button = bounds(label)
                assertTrue("$label continua à mão: $button, visor $enlarged", button.height() > 0 && button.top >= enlarged.bottom)
            }
            screenshot("arquiteto-camera")
            clickText("Alternar botões de medição")
            waitForText("Abrir editor de plantas")
            clickText("Abrir editor de plantas")
            waitForText("Área da planta")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            waitForText("Minhas plantas")
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            waitForText("Contar peças")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }

    /** Refreshed because a node that only moved can still be cached with its previous position. */
    private fun bounds(text: String) = android.graphics.Rect().also { area ->
        node(text)!!.apply { refresh() }.getBoundsInScreen(area)
    }

    /** Saved with the CI test reports so the layout can be reviewed without a device. */
    private fun screenshot(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        val image = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        java.io.File(folder).mkdirs()
        java.io.File(folder, "$name.png").outputStream().use {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun node(text: String): AccessibilityNodeInfo? {
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow ?: return null
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (current.text?.toString()?.contains(text) == true ||
                current.contentDescription?.toString()?.contains(text) == true) return current
            for (index in 0 until current.childCount) current.getChild(index)?.let(pending::addLast)
        }
        return null
    }

    private fun waitForText(text: String) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 10_000
        while (node(text) == null && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
        assertTrue("Tela esperada: $text. Nós visíveis: ${dump()}", node(text) != null)
    }

    private fun waitUntilGone(text: String) {
        val deadline = android.os.SystemClock.elapsedRealtime() + 10_000
        while (node(text) != null && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
        assertTrue("Deveria sumir: $text. Nós visíveis: ${dump()}", node(text) == null)
    }

    private fun dump(): String {
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow ?: return "sem janela"
        val found = mutableListOf<String>()
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            val label = listOfNotNull(current.text?.toString(), current.contentDescription?.toString())
            if (label.isNotEmpty()) found += label.joinToString("|")
            for (index in 0 until current.childCount) current.getChild(index)?.let(pending::addLast)
        }
        return found.joinToString("; ")
    }

    private fun clickText(text: String) {
        var target = node(text)
        repeat(8) {
            if (target?.isClickable == true) {
                assertTrue("Controle acessível: $text", target!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                return
            }
            target = target?.parent
        }
        throw AssertionError("Controle sem ação: $text")
    }
}
