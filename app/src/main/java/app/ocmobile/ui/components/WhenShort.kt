package app.ocmobile.ui.components

import app.ocmobile.data.I18n
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** When something happened, short: the time today, "Yesterday", the weekday within a week, the date before that. */
internal fun whenShort(at: Long, now: Long = System.currentTimeMillis()): String {
    if (at <= 0) return ""
    val loc = if (I18n.lang == "system") Locale.getDefault() else Locale.forLanguageTag(I18n.lang)
    fun day(t: Long) = java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
    fun f(p: String) = SimpleDateFormat(p, loc).format(Date(at))
    return when (day(now) - day(at)) { 0L -> f("HH:mm"); 1L -> I18n.t("Yesterday"); in 2L..6L -> f("EEE"); else -> f("d MMM") }
}
