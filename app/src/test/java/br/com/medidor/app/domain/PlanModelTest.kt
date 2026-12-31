package br.com.medidor.app.domain

import java.io.StringWriter
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanModelTest {
    private val thickness = WallFootprint.THICKNESS

    /** 100 px per meter, with the walls and openings given in meters. The middle of the image is at 6, 6. */
    private fun plan(vararg walls: List<Double>, openings: List<PlanOpening> = emptyList(), height: Double = 2.7) = PlanFloor(
        title = "Térreo", imageWidth = 1200, imageHeight = 1200, knownMeters = 6.0,
        referenceStart = PlanPoint(0f, 0f), referenceEnd = PlanPoint(.5f, 0f), wallHeightMeters = height, openings = openings,
        walls = walls.map { (a, b, c, d) -> PlanWall(point(a, b), point(c, d)) })

    private fun point(x: Double, y: Double) = PlanPoint((x / 12).toFloat(), (y / 12).toFloat())
    private fun wall(vararg ends: Double) = ends.toList()
    private fun model(vararg floors: PlanFloor) = PlanModel.of(ArchitectPlan(floors.toList()), allFloors = true)

    private val window = PlanOpening(0, OpeningType.WINDOW, .5, 1.2, .9, 1.2)
    private val door = PlanOpening(0, OpeningType.DOOR, .5, .9, 0.0, 2.1)
    private val room = arrayOf(wall(2.0, 2.0, 6.0, 2.0), wall(6.0, 2.0, 6.0, 5.0), wall(6.0, 5.0, 2.0, 5.0), wall(2.0, 5.0, 2.0, 2.0))

    /** Volume closed by the walls. It is only right when they have no hole, no overlap and every face looks outwards. */
    private fun PlanModel.volume() = surfaces().filter { it.material == ModelMaterial.WALL || it.material == ModelMaterial.CUT }.sumOf { face ->
        val a = face.corners.first()
        face.corners.drop(1).zipWithNext().sumOf { (b, c) ->
            (a.x * (b.y * c.z - b.z * c.y) + a.y * (b.z * c.x - b.x * c.z) + a.z * (b.x * c.y - b.y * c.x)) / 6
        }
    }

    @Test fun theModelIsNotTheMirrorImageOfThePlan() {
        val corners = model(plan(wall(1.0, 2.0, 3.0, 2.0))).surfaces().flatMap { it.corners }
        assertTrue("À esquerda na planta, à esquerda na maquete", corners.all { it.x < -2.9 })
        assertTrue("No alto da planta, ao fundo da maquete", corners.all { it.y > 3.9 })
        val camera = OrbitCamera(0.0, Math.PI / 2, Point3d(0.0, 0.0, 0.0))
        assertEquals("De cima, a maquete é igual à planta", 2.0 - 6.0, corners.map { camera.see(it).down }.average(), 1e-6)
    }

    @Test fun wallsAreClosedSolids() {
        assertEquals(4 * thickness * 2.7, model(plan(wall(2.0, 2.0, 6.0, 2.0))).volume(), 1e-4)
        val ring = (4 + thickness) * (3 + thickness) - (4 - thickness) * (3 - thickness)
        assertEquals(ring * 2.7, model(plan(*room)).volume(), 1e-4)
        assertEquals("Porta", (ring * 2.7) - .9 * 2.1 * thickness, model(plan(*room, openings = listOf(door))).volume(), 1e-4)
        assertEquals("Janela", (ring * 2.7) - 1.2 * 1.2 * thickness, model(plan(*room, openings = listOf(window))).volume(), 1e-4)
        assertEquals("Vão até o teto", (ring - .9 * thickness) * 2.7,
            model(plan(*room, openings = listOf(door.copy(heightMeters = 2.7)))).volume(), 1e-4)
        assertEquals("Parede que encosta", (ring + (3 - thickness) * thickness) * 2.7,
            model(plan(*room, wall(4.0, 2.0, 4.0, 5.0))).volume(), 1e-4)
        assertEquals("Paredes que se cruzam", (4 * thickness + 3 * thickness - thickness * thickness) * 2.7,
            model(plan(wall(2.0, 3.0, 6.0, 3.0), wall(4.0, 2.0, 4.0, 5.0))).volume(), 1e-4)
    }

    @Test fun openingsAreFilledAsTheyAreInTheHouse() {
        fun has(floor: PlanFloor, material: ModelMaterial) = model(floor).surfaces().any { it.material == material }
        val single = wall(2.0, 2.0, 6.0, 2.0)
        assertTrue(has(plan(single, openings = listOf(window)), ModelMaterial.GLASS))
        assertTrue(!has(plan(single, openings = listOf(door)), ModelMaterial.GLASS))
        assertTrue("O piso atravessa a porta", has(plan(single, openings = listOf(door)), ModelMaterial.FLOOR))
        assertTrue(!has(plan(single), ModelMaterial.FLOOR))
        val glass = model(plan(single, openings = listOf(window))).surfaces().single { it.material == ModelMaterial.GLASS }.corners
        assertEquals(.9, glass.minOf { it.z }, 1e-9)
        assertEquals(2.1, glass.maxOf { it.z }, 1e-9)
        assertEquals(1.2, glass.maxOf { it.x } - glass.minOf { it.x }, 1e-5)
    }

    /** Area of the floor, which must look up everywhere. */
    private fun ground(floor: PlanFloor) = model(floor).surfaces().filter { it.material == ModelMaterial.FLOOR }.sumOf { face ->
        assertEquals(1.0, face.normal.z, 1e-9)
        face.corners.indices.sumOf { face.corners[it].x * face.corners[(it + 1) % face.corners.size].y -
            face.corners[(it + 1) % face.corners.size].x * face.corners[it].y } / 2
    }

    @Test fun thereIsFloorWhereTheWallsDoNotCloseARoom() {
        assertEquals("Um lado aberto", 12.0, ground(plan(*room.take(3).toTypedArray())), 1e-3)
        assertEquals("Só duas paredes, em L", 12.0, ground(plan(*room.take(2).toTypedArray())), 1e-3)
        assertEquals("Duas paredes frente a frente", 12.0, ground(plan(room[0], room[2])), 1e-3)
        // The porch of Diego's plan: a loose wall on the left and the front wall stopping before it.
        val porch = arrayOf(wall(2.0, 5.0, 2.0, 8.2), wall(3.0, 8.0, 6.0, 8.0), wall(6.0, 8.0, 6.0, 5.0))
        assertEquals("Varanda com o canto aberto", 24.0, ground(plan(*room, *porch)), 1e-3)
        assertEquals("O recuo do canto fica fora da casa", 12.0 + 6.0,
            ground(plan(*room, wall(2.0, 5.0, 2.0, 8.0), wall(2.0, 8.0, 4.0, 8.0), wall(4.0, 8.0, 4.0, 5.0))), 1e-3)
    }

    @Test fun theFloorFollowsSlantedWallsAndACrookedPlan() {
        // A corner cut at 45 degrees, with the side in front of it open.
        val cut = arrayOf(wall(2.0, 2.0, 7.0, 2.0), wall(7.0, 2.0, 9.0, 4.0), wall(9.0, 4.0, 9.0, 7.0), wall(2.0, 7.0, 2.0, 2.0))
        assertEquals(35.0 - 2.0, ground(plan(*cut)), 1e-3)
        fun turned(x: Double, y: Double) = (Math.toRadians(20.0)).let {
            6 + (x - 6) * Math.cos(it) - (y - 6) * Math.sin(it) to 6 + (x - 6) * Math.sin(it) + (y - 6) * Math.cos(it)
        }
        val crooked = cut.map { (a, b, c, d) ->
            val (x1, y1) = turned(a, b)
            val (x2, y2) = turned(c, d)
            wall(x1, y1, x2, y2)
        }
        assertEquals("Planta torta na imagem", 35.0 - 2.0, ground(plan(*crooked.toTypedArray())), .01)
    }

    @Test fun everyClosedRoomIsOverTheFloor() {
        val random = Random(3)
        repeat(200) {
            fun place() = 1 + random.nextInt(11).toDouble() + if (it % 2 == 0) 0.0 else random.nextDouble() * .5
            val floor = plan(*List(9) {
                val (x, y) = place() to place()
                when (random.nextInt(3)) { 0 -> wall(x, y, place(), y); 1 -> wall(x, y, x, place()); else -> wall(x, y, place(), place()) }
            }.filter { (a, b, c, d) -> hypot(a - c, b - d) > .5 }.toTypedArray())
            val area = ground(floor)
            assertTrue("$area", area >= PlanRooms.find(floor).totalM2 - .05 && area <= 145)
        }
    }

    @Test fun everyRoomHasItsFloorEvenWhenItIsNotConvex() {
        assertEquals(12.0, ground(plan(*room)), 1e-3)
        val corners = listOf(2.0 to 2.0, 8.0 to 2.0, 8.0 to 5.0, 5.0 to 5.0, 5.0 to 9.0, 2.0 to 9.0)
        val shaft = listOf(3.0 to 3.0, 4.0 to 3.0, 4.0 to 4.0, 3.0 to 4.0)
        fun loop(points: List<Pair<Double, Double>>) = points.indices.map {
            wall(points[it].first, points[it].second, points[(it + 1) % points.size].first, points[(it + 1) % points.size].second)
        }
        assertEquals(30.0, ground(plan(*loop(corners).toTypedArray())), 1e-3)
        val withShaft = plan(*(loop(corners) + loop(shaft)).toTypedArray())
        assertEquals("O vão interno também tem piso", 30.0, ground(withShaft), 1e-3)
        assertEquals(29.0, PlanRooms.find(withShaft).all.maxOf { it.areaM2 }, 1e-3)
    }

    @Test fun linesFollowTheHouseAndNotThePiecesOfTheWall() {
        val edges = model(plan(*room, wall(4.0, 2.0, 4.0, 5.0), openings = listOf(window.copy(centerFraction = .25, widthMeters = 1.0))))
            .surfaces().flatMap { it.edges }
        val vertical = edges.filter { (a, b) -> abs(a.x - b.x) < 1e-6 && abs(a.y - b.y) < 1e-6 }
        val full = vertical.filter { (a, b) -> abs(b.z - a.z) > 2.69 }.map { (a, _) -> Math.round(a.x * 100) to Math.round(a.y * 100) }.toSet()
        // Four outer corners and four in each of the two rooms.
        assertEquals(12, full.size)
        assertTrue("Ao lado da janela só há linha na altura dela",
            vertical.filter { (a, b) -> abs(b.z - a.z) < 2.69 }.all { (a, b) -> abs(min(a.z, b.z) - .9) < 1e-6 && abs(max(a.z, b.z) - 2.1) < 1e-6 })
    }

    @Test fun storeysAreStackedAndKeepTheirPosition() {
        val lower = plan(*room)
        val upper = lower.copy(title = "2º", offsetXMeters = 1.5, offsetYMeters = -.75)
        val both = model(lower, upper)
        val (first, second) = both.storeys.map { storey -> storey.blocks.flatMap { it.surfaces }.flatMap { it.corners } }
        assertTrue(first.all { it.z in 0.0..2.7 } && second.all { it.z in 2.7..5.4 })
        first.zip(second).forEach { (a, b) ->
            assertEquals(1.5, b.x - a.x, 1e-8)
            assertEquals("A planta conta y para baixo, a maquete para cima", .75, b.y - a.y, 1e-8)
        }
        val alone = PlanModel.of(ArchitectPlan(listOf(lower, upper), selectedFloor = 1), allFloors = false)
        assertEquals(listOf(1), alone.storeys.map { it.floorIndex })
        assertEquals("Sozinho, o andar fica no chão", 0.0, alone.surfaces().flatMap { it.corners }.minOf { it.z }, 1e-9)
    }

    @Test fun onItsSheetTheFloorStaysWhereItWasDrawn() {
        val ground = plan(wall(1.0, 1.0, 9.0, 1.0)).copy(offsetXMeters = 3.0, offsetYMeters = 1.0, rotationDegrees = 30.0)
        val upper = plan(*room).copy(title = "2º", imageFile = "planta.jpg", offsetXMeters = 5.0, offsetYMeters = -2.0, rotationDegrees = 90.0)
        val roof = upper.copy(title = "3º")
        val project = ArchitectPlan(listOf(ground, upper, roof), selectedFloor = 1)
        fun ends(storey: ModelStorey) = storey.blocks.flatMap { it.surfaces }.flatMap { it.corners }
            .map { listOf(it.x, it.y, it.z) }.reduce { a, b -> a.zip(b, ::min) }
        val sheet = PlanModel.onSheet(project)
        assertEquals("O andar de baixo não atravessa a mesa", 2, sheet.storeys.size)
        val alone = ends(model(plan(*room)).storeys.single())
        ends(sheet.storeys[0]).zip(alone).forEach { (found, drawn) -> assertEquals(drawn, found, 1e-6) }
        ends(sheet.storeys[1]).zip(alone).forEachIndexed { axis, (found, drawn) ->
            assertEquals(if (axis == 2) 2.7 else drawn, found, 1e-6)
        }
        assertTrue(PlanModel.hasSheet(project))
        assertFalse("Sem imagem não há folha", PlanModel.hasSheet(project.copy(selectedFloor = 0)))
        assertFalse("Nada desenhado", PlanModel.hasSheet(ArchitectPlan(listOf(upper.copy(walls = emptyList())))))
    }

    @Test fun floorsKeepTheirRelativePositionOnTheSheet() {
        val base = plan(*room).copy(offsetXMeters = 2.0, offsetYMeters = -1.0, rotationDegrees = 40.0)
        val upper = plan(*room).copy(offsetXMeters = 4.0, offsetYMeters = 3.0, rotationDegrees = -20.0)
        fun distances(model: PlanModel): List<Double> {
            val (a, b) = model.storeys.map { storey -> storey.blocks.flatMap { it.surfaces }.flatMap { it.corners } }
            return a.zip(b) { p, q -> hypot(p.x - q.x, p.y - q.y) }
        }
        distances(model(base, upper)).zip(distances(PlanModel.onSheet(ArchitectPlan(listOf(base, upper))))).forEach { (project, sheet) ->
            assertEquals(project, sheet, 1e-6)
        }
    }

    @Test fun nothingIsBuiltWithoutScaleOrWalls() {
        assertTrue(model(plan()).isEmpty)
        assertTrue(model(plan(*room).copy(referenceEnd = null)).isEmpty)
    }

    /** What the painted picture shows at a point must be what is really nearest to the viewer there. */
    @Test fun noWallShowsThroughAnother() {
        val house = plan(*room, wall(6.0, 5.0, 9.0, 8.0), wall(9.0, 8.0, 2.0, 8.0), wall(2.0, 8.0, 2.0, 5.0), wall(4.0, 2.0, 4.0, 5.0),
            wall(3.0, 4.0, 5.0, 7.0), wall(1.0, 6.5, 7.0, 6.5), wall(8.0, 2.0, 11.0, 3.0), wall(9.5, 1.0, 9.0, 5.0),
            openings = listOf(window, door.copy(wallIndex = 2), window.copy(wallIndex = 5), door.copy(wallIndex = 7, widthMeters = .8)))
        val model = model(house, house.copy(rotationDegrees = 20.0, walls = house.walls.take(6), openings = house.openings.take(3)))
        val random = Random(7)
        var compared = 0
        repeat(60) {
            val camera = OrbitCamera(random.nextDouble() * 7, .12 + random.nextDouble() * 1.36, Point3d(0.0, 0.0, 2.0))
            val painted = model.storeys.flatMap { storey -> storey.order.seenFrom(camera.toward).flatMap { storey.blocks[it].surfaces } }
                .filter { it.material != ModelMaterial.GLASS && camera.faces(it.normal) }.map { it.corners.map(camera::see) }
            repeat(400) {
                val right = random.nextDouble() * 12 - 6
                val down = random.nextDouble() * 10 - 5
                val depths = painted.mapNotNull { depthAt(it, right, down) }
                if (depths.isNotEmpty()) {
                    compared++
                    assertEquals(depths.min(), depths.last(), .003)
                }
            }
        }
        assertTrue("$compared", compared > 5_000)
    }

    /** Distance of a painted face at a point of the screen, or null when the point is outside it or on its border. */
    private fun depthAt(face: List<SeenPoint>, right: Double, down: Double): Double? {
        val turns = face.indices.map {
            val a = face[it]
            val b = face[(it + 1) % face.size]
            val length = kotlin.math.hypot(b.right - a.right, b.down - a.down)
            if (length < 1e-9) return@map null
            ((b.right - a.right) * (down - a.down) - (b.down - a.down) * (right - a.right)) / length
        }.filterNotNull()
        if (!turns.all { it > .002 } && !turns.all { it < -.002 }) return null
        val (a, b, c) = face
        val ux = b.right - a.right; val uy = b.down - a.down; val uz = b.distance - a.distance
        val vx = c.right - a.right; val vy = c.down - a.down; val vz = c.distance - a.distance
        val flat = ux * vy - uy * vx
        if (abs(flat) < 1e-6) return null
        val s = ((right - a.right) * vy - (down - a.down) * vx) / flat
        val t = (ux * (down - a.down) - uy * (right - a.right)) / flat
        return a.distance + s * uz + t * vz
    }

    @Test fun theExportedFileStandsUpAndKeepsTheSameSide() {
        val text = StringWriter().also {
            ObjModelExporter.write(ArchitectPlan(listOf(plan(wall(1.0, 2.0, 3.0, 2.0), openings = listOf(window)))), it)
        }.toString()
        val points = text.lines().filter { it.startsWith("v ") }.map { line -> line.split(" ").drop(1).map(String::toDouble) }
        assertEquals("Y para cima", 2.7, points.maxOf { it[1] }, 1e-6)
        assertTrue("O alto da planta fica no fundo, em Z negativo", points.all { it[0] < 0 && it[2] < 0 })
        assertTrue(text.contains("g Paredes\n") && text.contains("g Vidros\n"))
    }
}
