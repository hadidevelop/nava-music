package com.navamusic.app.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioJsonTest {
    @Test fun parsesRealAnswer() {
        val json = javaClass.classLoader!!.getResource("fixtures/radio_ir.json")!!.readText()
        val list = RadioJson.stations(json)
        assertTrue(list.isNotEmpty())
        assertTrue(list.all { it.url.startsWith("http") && it.uuid.isNotBlank() })
        assertTrue(list.all { it.countryCode == "IR" })
    }

    @Test fun skipsBadEntries() {
        val json = """[{"stationuuid":"a","name":" X ","url_resolved":"https://s/x","tags":"pop, rock ,,jazz"},
            {"stationuuid":"b","url":"rtsp://nope"},{"name":"no id","url":"http://a"},
            {"stationuuid":"a","name":"dup","url":"http://s"}]"""
        val list = RadioJson.stations(json)
        assertEquals(1, list.size)
        assertEquals("X", list[0].name)
        assertEquals(listOf("pop", "rock", "jazz"), list[0].tags)
    }

    @Test fun queryPath() {
        val p = StationQuery(name = "رادیو جوان", countryCode = "IR", limit = 10).path()
        assertTrue(p.startsWith("/json/stations/search?hidebroken=true"))
        assertTrue(p.contains("countrycode=IR"))
        assertTrue(p.contains("name=%D8%B1"))
        assertTrue(p.contains("limit=10"))
    }
}
