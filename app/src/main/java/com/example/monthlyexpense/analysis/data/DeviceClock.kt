package com.example.monthlyexpense.analysis.data

import java.time.*

/** Resolve the device zone on each preparation, including after a timezone broadcast. */
internal class DeviceClock : Clock() {
    override fun getZone():ZoneId=ZoneId.systemDefault()
    override fun withZone(zone:ZoneId):Clock=Clock.system(zone)
    override fun instant():Instant=Instant.now()
}
