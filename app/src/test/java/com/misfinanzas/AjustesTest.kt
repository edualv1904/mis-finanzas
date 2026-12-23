package com.misfinanzas

import org.junit.Assert.assertEquals
import org.junit.Test

class AjustesTest {
    private val tarjetas = listOf("Azul", "Morada", "Naranja", "Verde")

    @Test fun ordenElegidoYNuevasAlFinal() {
        assertEquals(tarjetas, Ajustes.enOrden(tarjetas, emptyList()) { it })
        assertEquals(listOf("Naranja", "Azul", "Morada", "Verde"), Ajustes.enOrden(tarjetas, listOf("Naranja", "Azul", "Ya borrada")) { it })
    }
}
