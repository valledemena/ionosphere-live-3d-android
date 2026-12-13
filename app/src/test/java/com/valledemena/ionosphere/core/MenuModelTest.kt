package com.valledemena.ionosphere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F8: catalogo puro del menu lateral. Criterio: ids unicos y estables,
 * todos los grupos con entradas, byGroup cubre el catalogo completo y
 * find es exacto.
 */
class MenuModelTest {

    @Test
    fun idsAreUniqueNonBlankAndLabelsPresent() {
        val ids = MenuGroup.entries.map { it.id }
        assertEquals("ids unicos", ids.size, ids.toSet().size)
        for (e in MenuGroup.entries) {
            assertTrue("id no vacio ni con espacios: '${e.id}'", e.id.isNotBlank() && e.id == e.id.trim())
            assertTrue("id con patron dominio.elemento: '${e.id}'", e.id.contains('.'))
            assertTrue("etiqueta no vacia para ${e.id}", e.label.isNotBlank())
        }
    }

    @Test
    fun everyGroupHasEntries() {
        val grouped = MenuGroup.byGroup()
        assertEquals("todos los grupos presentes", MenuGroup.Group.entries.size, grouped.size)
        for ((g, list) in grouped) {
            assertTrue("grupo $g no vacio", list.isNotEmpty())
        }
        // Los grupos con nombre propio del catalogo estan todos.
        for (g in MenuGroup.Group.entries) {
            assertTrue("el catalogo declara el grupo $g", MenuGroup.entries.any { it.group == g })
        }
    }

    @Test
    fun byGroupCoversAllEntriesExactlyOnce() {
        val flat = MenuGroup.byGroup().flatMap { it.second }
        assertEquals("misma cardinalidad", MenuGroup.entries.size, flat.size)
        assertEquals("mismos ids", MenuGroup.entries.map { it.id }.toSet(), flat.map { it.id }.toSet())
        for ((g, list) in MenuGroup.byGroup()) {
            for (e in list) assertEquals("entrada ${e.id} en su grupo", g, e.group)
        }
    }

    @Test
    fun findIsExact() {
        val first = MenuGroup.entries.first()
        assertEquals(first, MenuGroup.find(first.id))
        assertNull(MenuGroup.find("no.existe"))
        assertNull("case-sensitive", MenuGroup.find(first.id.uppercase()))
        assertNull("sin recorte de espacios", MenuGroup.find(" ${first.id}"))
    }

    @Test
    fun titlesAreNonEmptyAndDistinct() {
        val titles = MenuGroup.Group.entries.map { MenuGroup.title(it) }
        assertTrue("titulos no vacios", titles.all { it.isNotBlank() })
        assertEquals("titulos distintos", titles.size, titles.toSet().size)
    }
}
