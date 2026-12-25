package com.carry.stock

import com.carry.stock.data.Holding
import com.carry.stock.data.HoldingsBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldingsBackupTest {
    private val supported = mapOf("600938.SH" to "中国海油", "600036.SH" to "招商银行")

    @Test
    fun roundTripPreservesHoldings() {
        val holdings = listOf(
            Holding(1, "600938.SH", "中国海油", 20.5, 1000.0),
            Holding(2, "600036.SH", "招商银行", 35.25, 200.0),
        )
        val json = HoldingsBackup.toJson(holdings, "2026-12-25 11:20:00")
        val result = HoldingsBackup.parse(json, supported)
        assertNull(result.error)
        assertEquals(2, result.entries.size)
        assertEquals("600938.SH", result.entries[0].code)
        assertEquals("中国海油", result.entries[0].name)
        assertEquals(20.5, result.entries[0].costPrice, 0.0)
        assertEquals(1000.0, result.entries[0].shares, 0.0)
        assertEquals(35.25, result.entries[1].costPrice, 0.0)
        assertTrue(result.skipped.isEmpty())
    }

    @Test
    fun skipsUnsupportedAndInvalidEntries() {
        val json = """
            {"app":"hongheishu","schema":1,"holdings":[
              {"code":"600938.SH","cost_price":20.5,"shares":1000},
              {"code":"999999.SH","cost_price":10,"shares":100},
              {"code":"600036.SH","cost_price":0,"shares":100},
              {"code":"600036.SH","cost_price":"35","shares":100},
              {"code":"600036.SH","cost_price":35.2,"shares":-5}
            ]}
        """.trimIndent()
        val result = HoldingsBackup.parse(json, supported)
        assertNull(result.error)
        assertEquals(1, result.entries.size)
        assertEquals(4, result.skipped.size)
    }

    @Test
    fun rejectsWrongFileAndUnsupportedSchema() {
        assertNotNull(HoldingsBackup.parse("not json", supported).error)
        assertNotNull(HoldingsBackup.parse("""{"app":"other","schema":1,"holdings":[]}""", supported).error)
        assertNotNull(HoldingsBackup.parse("""{"app":"hongheishu","schema":2,"holdings":[]}""", supported).error)
        assertNotNull(HoldingsBackup.parse("""{"app":"hongheishu","schema":1}""", supported).error)
        val empty = HoldingsBackup.parse("\uFEFF" + """{"app":"hongheishu","schema":1,"holdings":[]}""", supported)
        assertNull(empty.error)
        assertTrue(empty.entries.isEmpty())
    }
}
