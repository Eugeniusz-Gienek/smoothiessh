package io.github.eugeniusz_gienek.smoothiessh

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupsTest {
    private val media = Host(id = "1", name = "Media box")
    private val router = Host(id = "2", name = "Router")

    private fun Saved.names() = groups.associate { it.name to it.hosts }

    @Test
    fun `groups come along with their servers`() {
        val saved = Saved(hosts = listOf(media, router)).grouped(mapOf(media to listOf("Home", "Films"), router to listOf("Home"), Host(id = "3") to emptyList()))
        assertEquals(mapOf("Films" to setOf("1"), "Home" to setOf("1", "2")), saved.names())
        assertEquals(listOf("Films", "Home"), saved.groups.map { it.name })
        // Once more changes nothing
        assertEquals(saved, saved.grouped(mapOf(media to listOf("Home", "Films"))))
    }

    @Test
    fun `a group that's there already gets more servers`() {
        val saved = Saved(groups = listOf(Group(id = "g", name = "home", hosts = setOf("9")))).grouped(mapOf(media to listOf("Home")))
        assertEquals(listOf(Group("g", "home", setOf("9", "1"))), saved.groups)
    }
}
