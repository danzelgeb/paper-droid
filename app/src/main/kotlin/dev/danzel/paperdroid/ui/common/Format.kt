package dev.danzel.paperdroid.ui.common

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
private val dateTimeFmt = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

fun LocalDate.display(): String = format(dateFmt)
fun Instant.display(): String = atZone(ZoneId.systemDefault()).format(dateTimeFmt)
fun Instant.displayDate(): String = atZone(ZoneId.systemDefault()).toLocalDate().display()

fun bytes(n: Long?): String {
    if (n == null) return "–"
    if (n < 1024) return "$n B"
    val units = listOf("KB", "MB", "GB", "TB")
    var v = n / 1024.0
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return "%.1f %s".format(v, units[i])
}
