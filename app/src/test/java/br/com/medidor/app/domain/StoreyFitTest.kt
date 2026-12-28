package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreyFitTest {
    /** Walls in meters over an image of 20 x 20 m, drawn in pixels of [pixelsPerMeter]. */
    private fun floor(title: String, front: PlanSide?, pixelsPerMeter: Double = 50.0, vararg walls: List<Double>): PlanFloor {
        fun point(x: Double, y: Double) = PlanPoint((x / 20).toFloat(), (y / 20).toFloat())
        val side = (20 * pixelsPerMeter).toInt()
        return PlanFloor(title, "a.jpg", side, side, 20.0, PlanPoint(0f, 0f), PlanPoint(1f, 0f), front = front,
            walls = walls.map { (ax, ay, bx, by) -> PlanWall(point(ax, ay), point(bx, by)) })
    }

    private fun wall(ax: Double, ay: Double, bx: Double, by: Double) = listOf(ax, ay, bx, by)

    /** 8 x 10 m, with the street below it in the image. */
    private val ground = floor("Térreo", PlanSide.BOTTOM, 50.0, wall(4.0, 3.0, 12.0, 3.0), wall(12.0, 3.0, 12.0, 13.0),
        wall(12.0, 13.0, 4.0, 13.0), wall(4.0, 13.0, 4.0, 3.0), wall(4.0, 7.0, 12.0, 7.0), wall(7.5, 7.0, 7.5, 13.0))

    private fun world(floor: PlanFloor) = floor.walls.map { wall ->
        listOf(wall.start, wall.end).map { PlanFloorPose.worldMeters(floor, it)!! }.sortedBy { (x, y) -> x * 100 + y }
    }

    private fun assertSamePlace(expected: List<Pair<Double, Double>>, actual: List<Pair<Double, Double>>, error: Double = .02) =
        expected.zip(actual).forEach { (a, b) ->
            assertEquals("$expected != $actual", a.first, b.first, error)
            assertEquals("$expected != $actual", a.second, b.second, error)
        }

    @Test fun aSmallerFloorGoesOverTheWallsBelowWithTheFrontsTogether() {
        // The back of the house has no second floor. Its plan is drawn elsewhere on the sheet and with other pixels.
        val upper = floor("2º andar", PlanSide.BOTTOM, 80.0, wall(9.0, 9.0, 17.0, 9.0), wall(17.0, 9.0, 17.0, 15.0),
            wall(17.0, 15.0, 9.0, 15.0), wall(9.0, 15.0, 9.0, 9.0), wall(12.5, 9.0, 12.5, 15.0))
        val result = StoreyFit.fit(listOf(ground, upper), 1)!!
        assertTrue(result.sure)
        assertEquals("O térreo não sai do lugar", ground, result.floors[0])
        val below = world(ground)
        val above = world(result.floors[1])
        assertSamePlace(below[2], above[2])
        assertSamePlace(below[4], above[0])
        assertSamePlace(below[5], above[4])
    }

    @Test fun thePlanOfTheUpperFloorCanBeTurnedInItsSheet() {
        // The same house with the street at each side of the image: a turn of the whole plan around the middle of the sheet.
        for (front in PlanSide.entries) for (lean in listOf(0.0, 3.0)) {
            val degrees = front.degrees - PlanSide.BOTTOM.degrees + lean
            fun turned(point: PlanPoint) = PlanFloorPose.rotate(point.x - .5, point.y - .5, degrees)
                .let { (x, y) -> PlanPoint((x + .5).toFloat(), (y + .5).toFloat()) }
            val upper = ground.copy(front = front, walls = ground.walls.drop(1).map { PlanWall(turned(it.start), turned(it.end)) })
            val result = StoreyFit.fit(listOf(ground, upper), 1)!!
            assertTrue("$front", result.sure)
            world(ground).drop(1).zip(world(result.floors[1])).forEach { (a, b) -> assertSamePlace(a, b, .05) }
        }
    }

    @Test fun aThirdFloorFollowsTheSecond() {
        val second = ground.copy(offsetXMeters = 1.5, offsetYMeters = -2.0, rotationDegrees = 90.0)
        val result = StoreyFit.fit(listOf(ground, second, ground), 2)!!
        world(second).zip(world(result.floors[2])).forEach { (a, b) -> assertSamePlace(a, b) }
    }

    @Test fun anEstimatedSizeBecomesTheOneOfTheOtherFloor() {
        val small = ground.copy(knownMeters = 17.0, scaleEstimated = true,
            openings = listOf(PlanOpening(0, OpeningType.WINDOW, .5, 1.7, 1.0, 1.0)))
        val above = StoreyFit.fit(listOf(ground, small), 1)!!.floors[1]
        assertEquals(20.0, above.knownMeters, .01)
        assertEquals("As janelas crescem junto", 2.0, above.openings.single().widthMeters, .01)
        world(ground).zip(world(above)).forEach { (a, b) -> assertSamePlace(a, b) }
        assertFalse("O tamanho agora é o do térreo", above.scaleEstimated)

        val below = StoreyFit.fit(listOf(small, ground), 1)!!.floors
        assertEquals("Ou o térreo, quando só ele foi estimado", 20.0, below[0].knownMeters, .01)
        assertEquals(20.0, below[1].knownMeters, .0)
        assertEquals("A mesma planta tem um tamanho só, mesmo com outra medida", 20.0,
            StoreyFit.fit(listOf(ground, small.copy(scaleEstimated = false)), 1)!!.floors[1].knownMeters, .01)
        assertTrue("Dois tamanhos estimados continuam estimados",
            StoreyFit.fit(listOf(small, small), 1)!!.floors.all { it.scaleEstimated })
    }

    @Test fun anEstimatedFloorWithAnotherShapeTakesItsSizeFromTheWallsBelow() {
        // Only the front half has a second floor, and its size was guessed 13% too small.
        val upper = floor("2º andar", PlanSide.TOP, 50.0, wall(4.0, 3.0, 12.0, 3.0), wall(12.0, 3.0, 12.0, 9.0),
            wall(12.0, 9.0, 4.0, 9.0), wall(4.0, 9.0, 4.0, 3.0), wall(8.5, 3.0, 8.5, 9.0), wall(8.5, 5.0, 12.0, 5.0))
            .copy(knownMeters = 17.4, scaleEstimated = true)
        val result = StoreyFit.fit(listOf(ground, upper), 1)!!
        assertTrue(result.sure)
        assertEquals(20.0, result.floors[1].knownMeters, .05)
        val ends = world(result.floors[1]).flatten()
        val below = world(ground).flatten()
        assertEquals(below.minOf { it.first }, ends.minOf { it.first }, .05)
        assertEquals(below.maxOf { it.first }, ends.maxOf { it.first }, .05)
        assertEquals("Na frente", below.maxOf { it.second }, ends.maxOf { it.second }, .05)
        assertEquals("Até a parede do meio", -3.0, ends.minOf { it.second }, .05)
    }

    @Test fun withoutWallsInCommonTheFrontsStayTogetherAndSomeoneHasToCheck() {
        val upper = floor("2º andar", PlanSide.BOTTOM, 50.0, wall(5.0, 5.0, 8.3, 5.0), wall(8.3, 5.0, 8.3, 9.1),
            wall(8.3, 9.1, 5.0, 9.1), wall(5.0, 9.1, 5.0, 5.0), wall(5.9, 5.0, 5.9, 9.1), wall(5.0, 6.7, 8.3, 6.7), wall(7.1, 5.0, 7.1, 9.1))
        val result = StoreyFit.fit(listOf(ground, upper), 1)!!
        assertFalse(result.sure)
        val ends = world(result.floors[1]).flatten()
        assertEquals("Na mesma frente", 3.0, ends.maxOf { it.second }, .01)
        assertEquals("No meio", -2.0, (ends.minOf { it.first } + ends.maxOf { it.first }) / 2, .01)
    }

    /** A house with a step on each side, in a photo that says nothing about its size. */
    private val house = floor("Térreo", PlanSide.BOTTOM, 27.7, wall(2.0, 15.0, 18.0, 15.0), wall(2.0, 10.5, 9.0, 10.5), wall(4.0, 3.0, 9.0, 3.0),
        wall(4.0, 6.5, 17.0, 6.5), wall(9.0, 4.5, 17.0, 4.5), wall(12.5, 12.0, 18.0, 12.0), wall(9.0, 3.0, 9.0, 10.5), wall(4.0, 3.0, 4.0, 15.0),
        wall(17.0, 4.5, 17.0, 12.0), wall(12.5, 6.5, 12.5, 12.0), wall(2.0, 10.5, 2.0, 15.0), wall(14.0, 12.0, 14.0, 15.0),
        wall(18.0, 12.0, 18.0, 15.0)).copy(scaleEstimated = true)

    @Test fun theSamePhotoOnBothFloorsHasTheSameSizeInTheSamePlace() {
        fun check(below: PlanSide, above: PlanSide, size: Double, given: Boolean, too: Boolean) {
            val first = PlanSize.resized(house, size).copy(front = below, scaleEstimated = !given)
            val result = StoreyFit.fit(listOf(first, house.copy(front = above, scaleEstimated = !too)), 1)!!
            val case = "frente $below e $above, térreo x$size, medidas $given $too"
            assertTrue(case, result.sure)
            assertEquals(case, below != above, result.turned)
            assertEquals(case, below, result.floors[1].front)
            assertEquals(case, result.floors[0].knownMeters, result.floors[1].knownMeters, .001)
            world(result.floors[0]).zip(world(result.floors[1])).forEach { (a, b) -> assertSamePlace(a, b) }
        }
        for (below in PlanSide.entries) for (above in PlanSide.entries) check(below, above, 1.4, given = true, too = false)
        for (size in listOf(.5, 1.0, 2.0)) for (given in listOf(true, false)) for (too in listOf(true, false))
            check(PlanSide.BOTTOM, PlanSide.BOTTOM, size, given, too)
    }

    /** [house] in another photo: cut elsewhere, with other pixels and turned by [turn] quarters. */
    private fun photo(turn: Int): PlanFloor {
        fun point(at: PlanPoint) = PlanFloorPose.rotate(at.x * 20 - 10.0, at.y * 20 - 9.0, turn * 90.0)
            .let { (x, y) -> PlanPoint(((x + 11.5) / 24).toFloat(), ((y + 14.0) / 24).toFloat()) }
        return house.copy(title = "2º andar", imageWidth = 900, imageHeight = 900, knownMeters = 21.0,
            walls = house.walls.map { PlanWall(point(it.start), point(it.end)) })
    }

    @Test fun theSamePlanNeedsNoMarkOfTheFront() {
        for (turn in 0..3) for (below in listOf(null, PlanSide.BOTTOM)) for (marked in listOf(false, true)) {
            val side = PlanSide.entries[(PlanSide.BOTTOM.ordinal + turn) % 4]
            val case = "volta $turn, frente $below $marked"
            val floors = listOf(house.copy(front = below), photo(turn).copy(front = side.takeIf { marked }))
            assertFalse(case, StoreyFit.joined(floors[0], floors[1]))
            val placed = StoreyFit.fit(floors, 1)!!
            assertTrue(case, placed.sure)
            world(placed.floors[0]).zip(world(placed.floors[1])).forEach { (a, b) -> assertSamePlace(a, b, .05) }
            val known = below != null || marked
            assertEquals("$case: uma frente dá a outra", if (known) listOf(PlanSide.BOTTOM, side) else listOf(null, null), placed.floors.map { it.front })
        }
    }

    /** What happened when the plan of the ground floor was scanned again, or the question about the front was skipped. */
    @Test fun aFloorThatNeverGotItsPlaceIsPutOverTheWalls() {
        val floors = listOf(house.copy(front = null), photo(0).copy(front = PlanSide.BOTTOM), photo(0).copy(title = "3º andar"))
        assertEquals(1, StoreyFit.loose(floors))
        val settled = StoreyFit.settled(floors)
        for (upper in 1..2) world(settled[0]).zip(world(settled[upper])).forEach { (a, b) -> assertSamePlace(a, b, .05) }
        assertNull(StoreyFit.loose(settled))
        assertEquals("Já no lugar, nada muda", settled, StoreyFit.settled(settled))

        val byHand = StoreyFit.fit(listOf(house, house), 1)!!.floors.let { (below, above) -> listOf(below, above.copy(offsetYMeters = 1.7)) }
        assertEquals("O que foi movido depois de marcar a frente fica", byHand, StoreyFit.settled(byHand))
        assertEquals("mas o app oferece alinhar", 1, StoreyFit.loose(byHand))
    }

    /** The corners of the rectangle around a floor, where it is in the project. */
    private fun corners(floor: PlanFloor) = world(floor).flatten().let { ends ->
        listOf(ends.minOf { it.first } to ends.minOf { it.second }, ends.maxOf { it.first } to ends.maxOf { it.second })
    }

    /** Nothing but the outer rectangle is the same, 16 x 20 m in the photo of this one. */
    private val another = floor("2º andar", null, 80.0, wall(2.0, 0.0, 18.0, 0.0), wall(18.0, 0.0, 18.0, 20.0), wall(18.0, 20.0, 2.0, 20.0),
        wall(2.0, 20.0, 2.0, 0.0), wall(2.0, 5.0, 18.0, 5.0), wall(11.0, 5.0, 11.0, 20.0), wall(2.0, 14.0, 11.0, 14.0)).copy(scaleEstimated = true)

    @Test fun anotherPlanGoesStraightToTheCornersOfTheFloorBelow() {
        val floors = listOf(ground, another)
        assertEquals("O app oferece alinhar", 1, StoreyFit.loose(floors))
        val result = StoreyFit.fit(floors, 1)!!
        assertTrue(result.sure)
        assertEquals("O térreo não sai do lugar", ground, result.floors[0])
        assertSamePlace(corners(ground), corners(result.floors[1]))
        assertFalse("O tamanho é o do térreo", result.floors[1].scaleEstimated)
        assertNull("Ninguém marcou a frente", result.floors[1].front)
        assertEquals("Sozinho, ao abrir", result.floors, StoreyFit.settled(floors))
        assertNull(StoreyFit.loose(result.floors))
        assertEquals("De novo, no mesmo lugar", result.floors, StoreyFit.fit(result.floors, 1)!!.floors)
    }

    @Test fun theAreaIsTheOneOfTheBuildingOnEveryFloor() {
        val above = StoreyFit.fit(listOf(ground, another.copy(openings = listOf(PlanOpening(0, OpeningType.WINDOW, .5, 3.0, 1.0, 1.0)))), 1)!!.floors[1]
        for (floor in listOf(ground, above)) {
            val size = StoreyFit.rectangle(floor)!!
            assertEquals(8.0, size.width, .02)
            assertEquals(10.0, size.depth, .02)
            assertEquals(80.0, size.areaM2, .2)
            assertEquals("Os cômodos fecham o retângulo", 80.0, PlanRooms.find(floor).totalM2, .2)
        }
        assertEquals("As janelas ficam com o tamanho da casa", 1.5, above.openings.single().widthMeters, .01)
        assertNull(StoreyFit.rectangle(PlanFloor("Vazio")))
    }

    @Test fun aKnownSizeAboveGivesTheSizeToAllTheFloorsThatWereGuessed() {
        val guess = ground.copy(scaleEstimated = true)
        val two = StoreyFit.fit(listOf(guess, another), 1)!!.floors
        assertTrue(two.all { it.scaleEstimated })
        val floors = StoreyFit.fit(two + another.copy(title = "3º andar", scaleEstimated = false), 2)!!.floors
        for (floor in floors) assertEquals(16.0 * 20, StoreyFit.rectangle(floor)!!.areaM2, 1.0)
        assertSamePlace(corners(floors[0]), corners(floors[1]))
        assertSamePlace(corners(floors[0]), corners(floors[2]))
    }

    @Test fun aMeasuredFloorKeepsItsSizeInsideTheRectangleBelow() {
        val upper = floor("2º andar", null, 50.0, wall(9.0, 9.0, 17.0, 9.0), wall(17.0, 9.0, 17.0, 15.0),
            wall(17.0, 15.0, 9.0, 15.0), wall(9.0, 15.0, 9.0, 9.0))
        val placed = StoreyFit.settled(listOf(ground, upper))
        assertEquals(48.0, StoreyFit.rectangle(placed[1])!!.areaM2, .01)
        val (low, high) = corners(ground)
        val (from, to) = corners(placed[1])
        assertEquals(low.first, from.first, .02)
        assertEquals(high.first, to.first, .02)
        assertTrue("$from $to", from.second >= low.second - .02 && to.second <= high.second + .02)
    }

    @Test fun aPlanDrawnSidewaysIsTurnedToFitTheRectangle() {
        fun turned(point: PlanPoint) = PlanPoint(1 - point.y, point.x)
        val long = floor("Térreo", null, 50.0, wall(4.0, 3.0, 10.0, 3.0), wall(10.0, 3.0, 10.0, 15.0), wall(10.0, 15.0, 4.0, 15.0), wall(4.0, 15.0, 4.0, 3.0))
        val sideways = long.copy(walls = (long.walls + PlanWall(PlanPoint(.2f, .3f), PlanPoint(.5f, .3f))).map { PlanWall(turned(it.start), turned(it.end)) },
            scaleEstimated = true, knownMeters = 30.0)
        assertSamePlace(corners(long), corners(StoreyFit.fit(listOf(long, sideways), 1)!!.floors[1]))
    }

    @Test fun aFloorMovedOrTurnedByHandStaysThatWay() {
        val placed = StoreyFit.fit(listOf(ground.copy(front = null), another), 1)!!.floors
        val moved = listOf(placed[0], placed[1].copy(offsetXMeters = placed[1].offsetXMeters + 3, movedByHand = true))
        assertEquals(moved, StoreyFit.settled(moved))
        assertEquals("mas o app oferece alinhar", 1, StoreyFit.loose(moved))
        assertEquals(placed, StoreyFit.fit(moved, 1)!!.floors)
        val turned = generateSequence(placed) { StoreyFit.quarterTurned(it, 1)!!.floors }.take(5).toList()
        assertEquals(listOf(0.0, 90.0, 180.0, 270.0, 0.0), turned.map { (it[1].rotationDegrees + 360) % 360 })
        assertSamePlace(corners(ground), corners(turned[2][1]))
    }

    private fun stair(ax: Double, ay: Double, bx: Double, by: Double) =
        PlanStair(PlanPoint((ax / 20).toFloat(), (ay / 20).toFloat()), PlanPoint((bx / 20).toFloat(), (by / 20).toFloat()))

    private fun stairOf(floor: PlanFloor) = floor.stair!!.let { stair ->
        listOf(stair.from, stair.to).map { PlanFloorPose.worldMeters(floor, it)!! }
            .let { (a, b) -> listOf(minOf(a.first, b.first) to minOf(a.second, b.second), maxOf(a.first, b.first) to maxOf(a.second, b.second)) }
    }

    /** Smaller at the back and with a balcony over the street, 1.5 m out of [ground]. Only the side walls go on. */
    private val balcony = floor("2º andar", null, 80.0, wall(3.0, 4.0, 11.0, 4.0), wall(11.0, 4.0, 11.0, 12.5), wall(11.0, 12.5, 3.0, 12.5),
        wall(3.0, 12.5, 3.0, 4.0), wall(3.0, 6.0, 11.0, 6.0), wall(5.5, 6.0, 5.5, 12.5)).copy(stair = stair(3.0, 7.0, 4.0, 10.0))
    /** 4 m above the front wall of the house, by the left wall. */
    private val withStair = ground.copy(front = null, stair = stair(4.0, 9.0, 5.0, 12.0))

    @Test fun differentWallsLeaveThePlaceToTheStairs() {
        for (known in listOf(true, false)) {
            val upper = if (known) balcony else balcony.copy(knownMeters = 17.5, scaleEstimated = true)
            val result = StoreyFit.fit(listOf(withStair, upper), 1)!!
            assertSamePlace(stairOf(withStair), stairOf(result.floors[1]), .06)
            assertEquals("A sacada sai do retângulo", 4.5, corners(result.floors[1])[1].second, .1)
            assertEquals("No tamanho certo", 68.0, StoreyFit.rectangle(result.floors[1])!!.areaM2, 1.0)
            assertNull("Já está no lugar", StoreyFit.loose(result.floors))
            assertEquals(result.floors, StoreyFit.settled(result.floors))
        }
    }

    @Test fun theOuterCornersCorrectAStairThatWasReadALittleOff() {
        val upper = another.copy(stair = stair(2.3, 12.2, 4.2, 18.1))
        val result = StoreyFit.fit(listOf(withStair, upper), 1)!!
        assertSamePlace(corners(ground), corners(result.floors[1]))
        assertTrue(StoreyFit.stairGap(result.floors[0], result.floors[1])!! <= StoreyFit.SAME_STAIR)
    }

    @Test fun aStairWithFewerStepsOnOneFloorKeepsOneOfItsEnds() {
        val result = StoreyFit.fit(listOf(withStair, balcony.copy(stair = stair(3.0, 8.5, 4.0, 10.0))), 1)!!
        val (low, high) = stairOf(withStair)
        val (from, to) = stairOf(result.floors[1])
        assertTrue("$from $to", minOf(kotlin.math.abs(low.second - from.second), kotlin.math.abs(high.second - to.second)) < .02)
    }

    @Test fun theStairTellsWhichWayAPlanIsTurned() {
        fun turned(point: PlanPoint) = PlanPoint(1 - point.x, 1 - point.y)
        val upper = balcony.copy(walls = balcony.walls.map { PlanWall(turned(it.start), turned(it.end)) },
            stair = balcony.stair!!.let { PlanStair(turned(it.from), turned(it.to)) })
        val result = StoreyFit.fit(listOf(withStair, upper), 1)!!
        assertEquals(180.0, kotlin.math.abs(result.floors[1].rotationDegrees), .01)
        assertSamePlace(stairOf(withStair), stairOf(result.floors[1]), .06)
        assertNull("Sem escada nos dois, não há distância", StoreyFit.stairGap(ground, upper))
    }

    @Test fun aMeasureGivenLaterIsForTheWholeBuilding() {
        val joined = StoreyFit.fit(listOf(house, house), 1)!!.floors + floor("Garagem", PlanSide.BOTTOM, 50.0, wall(1.0, 1.0, 4.0, 1.0), wall(4.0, 1.0, 4.0, 3.0))
        for (index in 0..1) {
            val measured = PlanSize.corrected(joined[index], joined[index].referenceStart!!, joined[index].referenceEnd!!, 31.0)!!
            val floors = StoreyFit.resized(joined, index, measured)
            assertEquals(listOf(31.0, 31.0, 20.0), floors.map { it.knownMeters })
            assertEquals("O que não está nas mesmas paredes fica como estava", joined[2], floors[2])
            assertFalse(floors[0].scaleEstimated || floors[1].scaleEstimated)
            world(floors[0]).zip(world(floors[1])).forEach { (a, b) -> assertSamePlace(a, b) }
            assertEquals("E pode ser desfeito", joined, StoreyFit.resized(floors, index, joined[index]))
        }
    }

    @Test fun aFrontOfTheUpperFloorWithFewWallsInCommonStaysWhereItWasMarked() {
        val other = floor("2º andar", PlanSide.TOP, 50.0, wall(5.0, 5.0, 8.3, 5.0), wall(8.3, 5.0, 8.3, 7.2), wall(8.3, 7.2, 5.0, 7.2),
            wall(5.0, 7.2, 5.0, 5.0), wall(5.9, 5.0, 5.9, 7.2), wall(7.1, 5.0, 7.1, 7.2), wall(5.9, 6.0, 7.1, 6.0)).copy(scaleEstimated = true)
        val result = StoreyFit.fit(listOf(ground, other), 1)!!
        assertFalse(result.sure || result.turned)
        assertEquals(PlanSide.TOP, result.floors[1].front)
        val below = world(ground).flatten()
        val ends = world(result.floors[1]).flatten()
        assertEquals("Do tamanho todo do térreo", below.maxOf { it.first } - below.minOf { it.first }, ends.maxOf { it.first } - ends.minOf { it.first }, .05)
    }

    @Test fun nothingToDoWithoutTheWalls() {
        assertNull(StoreyFit.fit(listOf(ground, ground.copy(walls = emptyList())), 1))
        assertNull("O térreo não tem andar abaixo", StoreyFit.fit(listOf(ground), 0))
    }

    @Test fun aFloorLeftAlmostInPlaceIsPulledToTheWalls() {
        val near = StoreyFit.snapped(ground, ground.copy(offsetXMeters = .2, offsetYMeters = -.15))
        assertEquals(0.0, near.offsetXMeters, .01)
        assertEquals(0.0, near.offsetYMeters, .01)
        val far = ground.copy(offsetXMeters = 1.7, offsetYMeters = 1.7)
        assertEquals("Longe das paredes fica onde a pessoa deixou", far, StoreyFit.snapped(ground, far))
    }

    @Test fun theWallsBelowAreSeenInTheImageAndFollowTheFinger() {
        val upper = ground.copy(rotationDegrees = 90.0, offsetXMeters = 1.0)
        val slid = PlanFloorPose.slid(upper, 100.0, -50.0)
        val before = PlanFloorPose.seenFrom(upper, ground)
        val after = PlanFloorPose.seenFrom(slid, ground)
        before.zip(after).forEach { (a, b) ->
            assertEquals(a.start.x + 100, b.start.x, .01)
            assertEquals(a.start.y - 50, b.start.y, .01)
        }
        PlanFloorPose.seenFrom(ground, ground).zip(ground.walls).forEach { (seen, wall) ->
            assertEquals("Andares iguais", 0.0, (seen.start - ground.segment(wall).start).length, .01)
        }
    }

    @Test fun theFrontIsTheSideOfTheWallsNearTheTouch() {
        assertEquals(PlanSide.BOTTOM, PlanSide.nearest(ground, PlanPoint(.4f, .75f)))
        assertEquals(PlanSide.TOP, PlanSide.nearest(ground, PlanPoint(.4f, .1f)))
        assertEquals(PlanSide.LEFT, PlanSide.nearest(ground, PlanPoint(.1f, .4f)))
        assertEquals(PlanSide.RIGHT, PlanSide.nearest(ground, PlanPoint(.65f, .4f)))
        assertNull(PlanSide.nearest(PlanFloor("Térreo"), PlanPoint(.5f, .5f)))
    }
}
