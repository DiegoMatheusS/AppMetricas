package br.com.medidor.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelScaleTest {
    @Test fun theModelFitsOnATable() {
        assertEquals("Quarto de 3 m", 10, ModelScale.forTable(3.0))
        assertEquals("Casa de 12 m", 25, ModelScale.forTable(12.0))
        assertEquals("Casa de 20 m", 50, ModelScale.forTable(20.0))
        assertEquals("Maior que todas as escalas", 500, ModelScale.forTable(1000.0))
    }

    @Test fun buttonsGoThroughEveryScaleAndStopAtTheEnds() {
        val up = generateSequence(500, ModelScale::larger).toList()
        assertEquals("Chega ao tamanho real", 1, up.last())
        assertEquals(up.reversed(), generateSequence(1, ModelScale::smaller).toList())
        assertNull(ModelScale.larger(1))
        assertNull(ModelScale.smaller(500))
    }
}
