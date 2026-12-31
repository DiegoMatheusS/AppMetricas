package br.com.medidor.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import br.com.medidor.app.MainActivity
import br.com.medidor.app.data.ArchitectPlanStore
import br.com.medidor.app.data.MeasurementPreferences
import br.com.medidor.app.domain.ArchitectPlan
import br.com.medidor.app.domain.DoorSwing
import br.com.medidor.app.domain.FloorPlanMath
import br.com.medidor.app.domain.PlanFloor
import br.com.medidor.app.domain.PlanFloorPose
import br.com.medidor.app.domain.PlanPoint
import br.com.medidor.app.domain.PlanRooms
import br.com.medidor.app.domain.PlanWall
import br.com.medidor.app.vision.paintedPlan
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Walks through the editor with real touches and checks what was saved, not only what is shown. */
@RunWith(AndroidJUnit4::class)
class ArchitectEditorUiTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val screen = ScreenActions()
    private val storage by lazy { ArchitectPlanStore(instrumentation.targetContext) }
    private val floor get() = storage.load().floors.single()
    private lateinit var previous: ArchitectPlan
    private lateinit var activity: ComponentActivity
    @Volatile private var newFloors = 0

    @Before fun openEditorWithAPlanThatHasNoScale() {
        MeasurementPreferences(instrumentation.targetContext).controlsCollapsed = false
        previous = storage.load()
        savePlan(Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) })
        activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
        show()
    }

    private fun savePlan(image: Bitmap) =
        storage.save(ArchitectPlan(listOf(PlanFloor("Térreo", storage.saveImage(image), image.width, image.height))))

    private fun show(analyze: Boolean = false) {
        // Showing it again has to open the editor anew instead of going on with what the last one remembered.
        val opening = Any()
        // The new content only appears in the next frame; until then a touch would go to the old editor.
        instrumentation.runOnMainSync { activity.setContent { } }
        screen.gone("Área da planta")
        instrumentation.runOnMainSync {
            activity.setContent { MedidorTheme { key(opening) { ArchitectScreen({}, {}, { newFloors++ }, analyze) } } }
        }
        screen.node("Área da planta")
    }

    @After fun restoreProject() {
        instrumentation.runOnMainSync { activity.finish() }
        storage.save(previous)
    }

    /** Position on screen of a fraction of the square plan, which is centered in its area. */
    private fun at(x: Float, y: Float): Pair<Float, Float> {
        val area = screen.bounds("Planta original importada")
        val side = minOf(area.width(), area.height())
        return area.exactCenterX() + (x - .5f) * side to area.exactCenterY() + (y - .5f) * side
    }

    private fun tap(x: Float, y: Float) = at(x, y).let { (px, py) -> screen.tap(px, py); screen.settle() }

    private fun drag(fromX: Float, fromY: Float, toX: Float, toY: Float, hold: Long = 0) {
        val (ax, ay) = at(fromX, fromY)
        val (bx, by) = at(toX, toY)
        screen.drag(ax, ay, bx - ax, by - ay, hold)
        screen.settle()
    }

    /** From the palette to the plan. The piece stays above the finger, where it can be seen. */
    private fun dragPiece(piece: String, x: Float, y: Float) {
        val from = screen.bounds(piece)
        val (toX, toY) = at(x, y)
        val lift = 52 * instrumentation.targetContext.resources.displayMetrics.density
        screen.drag(from.exactCenterX(), from.exactCenterY(), toX - from.exactCenterX(), toY + lift - from.exactCenterY())
        screen.settle()
    }

    private fun open(tool: String) { screen.click(tool); screen.settle() }

    private fun length(wall: Int) = FloorPlanMath.wallLengthMeters(floor, floor.walls[wall])!!

    /** A new plan opens ready to be analyzed; the scale is only marked by who draws by hand. */
    private fun markScale() {
        open("Desenhar eu mesmo")
        screen.node("Escala da planta")
        tap(.1f, .1f); tap(.9f, .1f)
        assertFalse("Sem a distância digitada não há escala", floor.calibrated)
        screen.type("8")
        open("Aplicar")
        assertTrue("Escala salva", floor.calibrated)
    }

    /** A 7 x 5 m room, touched a little off. */
    private fun markScaleAndDrawRoom() {
        markScale()
        listOf(.15f to .2f, .85f to .21f, .84f to .7f, .16f to .69f, .16f to .21f).forEach { (x, y) -> tap(x, y) }
        assertEquals("Cinco toques fecham quatro paredes", 4, floor.walls.size)
    }

    @Test fun planStaysAboveTheButtonsAndGrowsWhenTheyAreHidden() {
        val area = screen.bounds("Área da planta")
        listOf("Voltar", "Desenhar paredes", "Ajustar paredes", "Portas e janelas", "Áreas dos cômodos", "Maquete 3D",
            "Planta, escala, andares, exportar e projeto", "Alternar botões de medição").forEach {
            assertTrue("$it abaixo da planta", screen.bounds(it).run { height() > 0 && top >= area.bottom })
        }
        open("Alternar botões de medição")
        assertTrue("Esconder os botões amplia a planta", screen.bounds("Área da planta").height() > area.height() + 80)
        open("Alternar botões de medição")
        open("Desenhar paredes")
        screen.node("Para desenhar à mão, marque a escala: toque nas duas pontas de uma medida que você conhece.")
    }

    @Test fun roughTouchesDrawASquareRoomThatCanBeAdjusted() {
        markScaleAndDrawRoom()
        val drawn = floor.walls
        val (top, right, bottom, left) = drawn
        assertEquals("Parede reta", top.start.y, top.end.y, .001f)
        assertEquals("Parede reta", right.start.x, right.end.x, .001f)
        assertEquals("Parede reta", bottom.start.y, bottom.end.y, .001f)
        assertEquals("O cômodo fecha no mesmo ponto", top.start, left.end)

        open("Ajustar paredes")
        tap(.5f, top.start.y)
        drag(top.end.x, top.end.y, top.end.x - .2f, top.end.y + .015f)
        val moved = floor.walls[0].end
        assertEquals("A ponta acompanha o dedo", top.end.x - .2f, moved.x, .03f)
        assertEquals("e continua reta", top.start.y, moved.y, .001f)
        assertEquals("A parede vizinha vem junto", moved, floor.walls[1].start)
        open("Desfazer")
        assertEquals(drawn, floor.walls)
        open("Refazer")
        assertEquals(moved, floor.walls[0].end)
        open("Desfazer")

        // The measure has to reach the wall selected last, not the one the button was first shown for.
        tap(right.start.x, .45f)
        screen.type("4")
        open("Aplicar")
        assertEquals("Medida exata na parede escolhida", 4.0, length(1), .001)
        assertEquals("A parede de cima não muda", top, floor.walls[0])
        assertEquals("O cômodo continua retangular", 4.0, length(3), .001)

        open("Excluir parede")
        assertEquals(3, floor.walls.size)
    }

    @Test fun eachUndoTakesBackOneTouchEvenWithTheButtonsHidden() {
        open("Alternar botões de medição")
        markScale()
        assertFalse("Nada para desfazer ainda", screen.isEnabled("Desfazer"))
        listOf(.15f to .2f, .85f to .2f, .85f to .7f).forEach { (x, y) -> tap(x, y) }
        val drawn = floor.walls
        assertEquals(2, drawn.size)
        open("Desfazer")
        assertEquals("Sai só a última parede", drawn.take(1), floor.walls)
        tap(.85f, .6f)
        assertEquals("e o desenho continua de onde ela começava", drawn[1].start, floor.walls[1].start)
        repeat(2) { open("Desfazer") }
        assertTrue(floor.walls.isEmpty())
        assertTrue("O primeiro ponto ainda está lá", screen.isEnabled("Terminar de desenhar"))
        open("Desfazer")
        assertFalse("e também sai", screen.isEnabled("Terminar de desenhar"))
        assertFalse(screen.isEnabled("Desfazer"))
    }

    /** No scale to mark and no wall to draw before the model. */
    @Test fun aPhotoOfAPlanBecomesAModelByItself() {
        savePlan(paintedPlan())
        MeasurementPreferences(instrumentation.targetContext).controlsCollapsed = true
        show(analyze = true)
        // The emulator is much slower than a phone.
        screen.node("Encontrei 5 paredes, 2 portas e 1 janela. O tamanho veio das medidas da planta.", seconds = 180)
        screen.node("Maquete 3D")
        assertEquals("${floor.walls}", 5, floor.walls.size)
        assertEquals("Largura escrita na planta", 8.0, floor.walls.indices.maxOf(::length), .25)
        open("Corrigir as paredes")
        screen.node("Ajustar paredes")
        open("Desfazer")
        assertTrue("Um toque tira tudo o que a análise pôs", floor.walls.isEmpty() && floor.openings.isEmpty())
    }

    @Test fun aTouchPlacesADoorThatAppearsInTheModel() {
        markScaleAndDrawRoom()
        open("Portas e janelas")
        open("Porta com dobradiça à esquerda")
        tap(.5f, floor.walls[0].start.y)
        val door = floor.openings.single()
        assertEquals("Na parede tocada", 0, door.wallIndex)
        assertEquals("No lugar tocado", .5, door.centerFraction, .03)
        open("Desfazer")
        assertTrue(floor.openings.isEmpty())
        open("Maquete 3D")
        screen.node("Recentralizar")
        assertTrue("A maquete pode ir para a câmera", screen.isEnabled("Ver na câmera (AR)"))
        open("Planta, escala, andares, exportar e projeto")
        screen.node("Analisar planta")
        open("Escala")
        screen.node("Distância real (m)")
    }

    @Test fun whatTheModelOffersIsInSight() {
        markScaleAndDrawRoom()
        open("Maquete 3D")
        listOf("Desfazer", "Refazer", "Adicionar andar", "Portas e janelas para colocar", "Ver na câmera (AR)", "Exportar",
            "Ajustar o tamanho", "Mostrar as linhas", "Recentralizar").forEach { assertTrue("$it à vista", screen.bounds(it).height() > 0) }
        open("Cores da maquete")
        screen.node("Cores: Branco.")
        open("Altura das paredes")
        screen.type("3")
        open("Aplicar")
        assertEquals("Altura das paredes", 3.0, floor.wallHeightMeters, .001)
        open("Exportar")
        listOf("Planta em PDF", "DXF para CAD", "Maquete 3D (OBJ)").forEach { assertTrue(it, screen.isEnabled(it)) }
        open("Maquete 3D")
        val drawn = floor.walls
        open("Desfazer")
        assertEquals("Desfaz sem sair do 3D", 3, floor.walls.size)
        open("Refazer")
        assertEquals(drawn, floor.walls)
    }

    @Test fun doorsAndWindowsAreDraggedToTheWallsAndOutOfThem() {
        markScaleAndDrawRoom()
        open("Portas e janelas")
        dragPiece("Janela", .5f, .45f)
        assertTrue("Longe das paredes não prende", floor.openings.isEmpty())
        val top = floor.walls[0].start.y
        dragPiece("Porta com dobradiça à direita", .4f, top + .03f)
        val door = floor.openings.single()
        assertEquals("Presa na parede mais próxima", 0, door.wallIndex)
        assertEquals("A parede vai para a direita: abre para baixo, com a dobradiça no começo",
            DoorSwing(hingeAtStart = true, toTheRight = true), door.swing)
        open("Trocar o lado da dobradiça")
        assertEquals(DoorSwing(hingeAtStart = false, toTheRight = true), floor.openings.single().swing)

        drag(.4f, top, .65f, top, hold = 800)
        val moved = floor.openings.single()
        assertTrue("Andou na parede: $moved", moved.wallIndex == 0 && moved.centerFraction > door.centerFraction + .2)
        assertEquals("Continua como estava", DoorSwing(hingeAtStart = false, toTheRight = true), moved.swing)
        drag(.65f, top, .84f, .45f, hold = 800)
        assertEquals("Passou para a outra parede", 1, floor.openings.single().wallIndex)
        drag(.84f, .45f, .5f, .45f, hold = 800)
        assertTrue("Solta longe das paredes, sai da planta", floor.openings.isEmpty())
        open("Desfazer")
        assertEquals("Desfazer traz de volta", 1, floor.openings.single().wallIndex)
    }

    @Test fun thePiecesOpenBesideThePlanAndCloseAgain() {
        markScaleAndDrawRoom()
        val area = screen.bounds("Área da planta")
        open("Portas e janelas para colocar")
        val pieces = screen.bounds("Janela")
        assertTrue("À direita, sem cobrir a planta", pieces.left >= screen.bounds("Área da planta").right)
        assertTrue("No alto", screen.bounds("Portas e janelas para colocar").bottom <= pieces.top)
        dragPiece("Janela", .4f, floor.walls[0].start.y + .03f)
        assertEquals("Presa na parede de cima", 0, floor.openings.single().wallIndex)
        open("Portas e janelas para colocar")
        assertEquals("A planta volta a ter a largura toda", area.width(), screen.bounds("Área da planta").width())
        assertNull("As peças somem", screen.find("Janela"))
    }

    /** Two plans of the same house: the upper floor only over its front half and drawn with the front at the top. */
    @Test fun aSecondFloorIsTurnedAndMovedInsideTheRectangleOfTheFirst() {
        fun wall(ax: Float, ay: Float, bx: Float, by: Float) = PlanWall(PlanPoint(ax, ay), PlanPoint(bx, by))
        val image = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val ground = PlanFloor("Térreo", storage.saveImage(image), 1000, 1000, 10.0, PlanPoint(0f, 0f), PlanPoint(1f, 0f),
            walls = listOf(wall(.2f, .1f, .8f, .1f), wall(.8f, .1f, .8f, .9f), wall(.8f, .9f, .2f, .9f), wall(.2f, .9f, .2f, .1f),
                wall(.2f, .5f, .8f, .5f), wall(.45f, .5f, .45f, .9f)))
        val upper = ground.copy(title = "2º andar", walls = listOf(wall(.3f, .3f, .9f, .3f), wall(.9f, .3f, .9f, .7f),
            wall(.9f, .7f, .3f, .7f), wall(.3f, .7f, .3f, .3f), wall(.65f, .3f, .65f, .7f)))
        storage.save(ArchitectPlan(listOf(ground, upper), selectedFloor = 1))
        show()
        open("Maquete 3D")
        open("Posição do andar")
        repeat(2) { open("Girar o andar um quarto de volta") }
        fun top() = storage.load().floors[1]
        val placed = top()
        assertEquals("Meia volta", 180.0, abs(placed.rotationDegrees), .5)
        // The front wall of both, in meters from the middle of the ground floor.
        val front = PlanFloorPose.worldMeters(placed, placed.walls[0].start)!!
        assertEquals("No canto da frente", 3.0, front.first, .03)
        assertEquals("No canto da frente", 4.0, front.second, .03)

        drag(.5f, .5f, .7f, .5f)
        assertEquals("As paredes de baixo acompanham o dedo", placed.offsetXMeters + 2, top().offsetXMeters, .4)
        assertTrue("O app não muda o que foi movido à mão", top().movedByHand)
        open("Encaixar sobre o andar de baixo")
        assertEquals("e o encaixe volta", placed.offsetXMeters, top().offsetXMeters, .03)

        open("Térreo")
        assertEquals("Os números no alto trocam de andar", 0, storage.load().selectedFloor)
        open("Adicionar andar")
        assertEquals("O botão pede a planta de mais um andar", 1, newFloors)
        assertEquals("que só existe quando a planta chega", 2, storage.load().floors.size)
    }

    @Test fun theStairsMarkedOnBothFloorsGoOneOverTheOther() {
        fun wall(ax: Float, ay: Float, bx: Float, by: Float) = PlanWall(PlanPoint(ax, ay), PlanPoint(bx, by))
        val image = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val ground = PlanFloor("Térreo", storage.saveImage(image), 1000, 1000, 10.0, PlanPoint(0f, 0f), PlanPoint(1f, 0f),
            walls = listOf(wall(.2f, .1f, .8f, .1f), wall(.8f, .1f, .8f, .9f), wall(.8f, .9f, .2f, .9f), wall(.2f, .9f, .2f, .1f)))
        val upper = ground.copy(title = "2º andar", walls = listOf(wall(.3f, .3f, .7f, .3f), wall(.7f, .3f, .7f, .8f),
            wall(.7f, .8f, .3f, .8f), wall(.3f, .8f, .3f, .3f)))
        storage.save(ArchitectPlan(listOf(ground, upper)))
        show()
        open("Planta, escala, andares, exportar e projeto")
        open("Andares")
        open("Marcar a escada")
        tap(.4f, .4f)
        screen.node("Agora toque no canto oposto da escada.")
        tap(.5f, .6f)
        screen.node("Escada marcada. Marque também no 2º andar, nos números do alto.")
        open("2º andar")
        tap(.5f, .5f)
        tap(.6f, .7f)
        val floors = storage.load().floors
        val (below, above) = floors.map { PlanFloorPose.worldMeters(it, it.stair!!.from)!! }
        assertEquals("Escada sobre escada", below.first, above.first, .3)
        assertEquals("Escada sobre escada", below.second, above.second, .3)
        open("Tirar a escada")
        assertNull(storage.load().floors[1].stair)
    }

    @Test fun aFloorIsDeletedOnlyAfterAskingAndUndoBringsItBack() {
        markScaleAndDrawRoom()
        val ground = floor
        val plan = ArchitectPlan(listOf(ground, ground.copy(title = "2º andar")), selectedFloor = 1)
        storage.save(plan)
        show()
        // The bin stays beside the floors whatever tool is open.
        open("Desenhar paredes")
        open("Excluir andar")
        screen.node("Excluir 2º andar?")
        open("Cancelar")
        assertEquals("Cancelar não muda nada", plan, storage.load())
        open("Excluir andar")
        open("Excluir")
        screen.node("2º andar excluído. Desfazer traz de volta.")
        assertEquals(ground, floor)
        open("Desfazer")
        screen.node("2º andar de volta.")
        assertEquals(plan, storage.load())

        open("Térreo")
        open("Excluir andar")
        screen.node("Excluir Térreo?")
        open("2º andar")
        screen.node("Excluir 2º andar?")
        open("Excluir")
        assertEquals("Sai o andar escolhido, e não o que está aberto", ArchitectPlan(listOf(ground)), storage.load())
        screen.gone("Excluir andar")
    }

    /** The size of the ground floor was corrected to twice what the app guesses for the photo of the upper one. */
    @Test fun theSamePlanOnBothFloorsHasTheSizeOfTheWholeHouse() {
        fun wall(ax: Float, ay: Float, bx: Float, by: Float) = PlanWall(PlanPoint(ax, ay), PlanPoint(bx, by))
        val image = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val ground = PlanFloor("Térreo", storage.saveImage(image), 1000, 1000, 20.0, PlanPoint(0f, 0f), PlanPoint(1f, 0f),
            walls = listOf(wall(.2f, .1f, .8f, .1f), wall(.8f, .1f, .8f, .9f), wall(.8f, .9f, .4f, .9f), wall(.4f, .9f, .4f, .5f),
                wall(.4f, .5f, .2f, .5f), wall(.2f, .5f, .2f, .1f), wall(.4f, .6f, .8f, .6f)))
        val upper = ground.copy(title = "2º andar", knownMeters = 10.0, scaleEstimated = true)
        storage.save(ArchitectPlan(listOf(ground, upper), selectedFloor = 1))
        show()
        open("Maquete 3D")
        screen.node("Alinhar andares")
        fun corners() = storage.load().floors.map { floor -> floor.walls.map { PlanFloorPose.worldMeters(floor, it.start)!! } }
        fun assertSame(width: Double) = corners().let { (below, above) ->
            assertEquals(width, below.maxOf { it.first } - below.minOf { it.first }, .01)
            below.zip(above).forEach { (a, b) -> assertEquals(a.first, b.first, .03); assertEquals(a.second, b.second, .03) }
        }
        assertSame(12.0)
        screen.node("2º andar: 12,00 × 16,00 m = 192,00 m². 2 andares: 384,00 m².")
        open("Posição do andar")
        drag(.5f, .5f, .6f, .5f)
        assertTrue("Fora do lugar", abs(corners().let { (below, above) -> below[0].first - above[0].first }) > 1)
        open("Maquete 3D")
        open("Térreo")
        screen.node("O 2º andar está fora do andar de baixo. Toque em Alinhar andares.")
        open("Alinhar andares")
        screen.node("Andares alinhados pelos cantos de fora.")
        assertSame(12.0)
        open("Ajustar o tamanho")
        screen.type("30")
        open("Aplicar")
        screen.node("Tamanho ajustado.")
        assertSame(18.0)
    }

    @Test fun aClosedRoomShowsItsAreaAndReceivesAName() {
        markScaleAndDrawRoom()
        val area = PlanRooms.find(floor).all.single().areaM2
        assertEquals("Largura vezes altura", length(0) * length(1), area, .01)
        screen.node("Cômodo fechado: ${formatMeters(area)} m². Dê um nome em Áreas.")
        open("Áreas dos cômodos")
        screen.node("Sem nome · ${formatMeters(area)} m²")
        tap(.5f, .4f)
        open("Cozinha")
        screen.node("Cozinha · ${formatMeters(area)} m²")
        assertEquals("Cozinha", floor.roomNames.single().name)
        screen.type("Copa")
        open("Aplicar")
        assertEquals("Trocar o nome não cria outro", listOf("Copa"), floor.roomNames.map { it.name })
        assertEquals("Copa", PlanRooms.find(floor).all.single().name)
    }
}
