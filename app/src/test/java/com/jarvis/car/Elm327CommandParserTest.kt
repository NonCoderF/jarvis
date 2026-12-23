package com.jarvis.car

import com.jarvis.car.data.obd.Elm327CommandParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Elm327CommandParserTest {
    @Test fun parsesRpm() = assertEquals(1500.0, Elm327CommandParser.parsePid("010C", "41 0C 17 70 >")!!, 0.01)
    @Test fun parsesCompactRpmFromAts0() = assertEquals(1500.0, Elm327CommandParser.parsePid("010C", "410C1770>")!!, 0.01)
    @Test fun parsesSpeed() = assertEquals(42.0, Elm327CommandParser.parsePid("010D", "41 0D 2A >")!!, 0.01)
    @Test fun parsesTemperature() = assertEquals(50.0, Elm327CommandParser.parsePid("0105", "41 05 5A >")!!, 0.01)
    @Test fun rejectsNoData() = assertNull(Elm327CommandParser.parsePid("010C", "NO DATA >"))
}
