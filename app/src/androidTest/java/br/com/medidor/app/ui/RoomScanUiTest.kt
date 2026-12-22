package br.com.medidor.app.ui

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.data.RoomScan
import br.com.medidor.app.data.RoomScanStore
import br.com.medidor.app.domain.OpeningType
import br.com.medidor.app.domain.RoomOpening
import br.com.medidor.app.domain.RoomPoint
import br.com.medidor.app.domain.RoomShape
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomScanUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val screen = ScreenRobot(instrumentation)
    private val store by lazy { RoomScanStore(instrumentation.targetContext) }
    private val room = RoomScan("Sala de teste", 1_766_000_000_000, RoomShape(listOf(
        RoomPoint(0.0, 0.0), RoomPoint(5.0, 0.0), RoomPoint(5.0, 2.0),
        RoomPoint(2.0, 2.0), RoomPoint(2.0, 4.0), RoomPoint(0.0, 4.0)), 2.7,
        listOf(RoomOpening(5, OpeningType.DOOR, 2.6, .8, 0.0, 2.1), RoomOpening(0, OpeningType.WINDOW, 1.6, 1.8, 1.0, 1.1))), .04)

    @Before @After fun removeRooms() = store.list().forEach { store.delete(it.id) }

    @Test fun storeKeepsRenamesAndDeletesRooms() {
        val id = store.save(room)
        assertEquals(room, store.list().single().scan)
        store.rename(id, "  Quarto ")
        assertEquals(room.copy(name = "Quarto"), store.list().single().scan)
        store.delete(id)
        assertTrue(store.list().isEmpty())
    }

    @Test fun savedRoomShowsPlanModelAndCanBeDeleted() {
        store.save(room)
        val activity = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            screen.click("Scanner 3D")
            screen.click("Cômodo")
            screen.waitFor("Escanear cômodo")
            screen.waitFor("Piso 14,0 m² · Altura 2,70 m")
            screen.screenshot("comodo-lista")
            screen.click("Sala de teste")
            screen.waitFor("Planta do cômodo. Paredes: 5,00 m, 2,00 m, 3,00 m")
            screen.screenshot("comodo-planta")
            screen.click("3D")
            screen.waitFor("Modelo 3D do cômodo")
            screen.screenshot("comodo-3d")
            screen.scrollTo("1 porta e 1 janela")
            screen.scrollTo("Excluir")
            screen.click("Excluir")
            screen.waitFor("Excluir este cômodo?")
            screen.click("Cancelar")
            screen.click("Ver todos")
            screen.waitFor("Cômodos salvos")
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}
