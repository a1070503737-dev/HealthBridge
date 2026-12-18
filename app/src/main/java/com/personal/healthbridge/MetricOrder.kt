package com.personal.healthbridge

/** Only metric names go to preferences. An empty preference keeps data-first sorting. */
internal fun readMetricOrder(encoded: String?): List<Metric> {
    val known = Metric.entries.associateBy { it.name }
    return encoded.orEmpty().split(',').mapNotNull(known::get).distinct()
}

internal fun dashboardOrder(defaults: List<Metric>, saved: List<Metric>): List<Metric> =
    (saved.filter { it in defaults } + defaults).distinct()

/** Keep the slots of temporarily disabled metrics. New selections go to the end. */
internal fun mergeMetricOrder(saved: List<Metric>, reordered: List<Metric>): List<Metric> {
    val visible = reordered.iterator()
    return (saved + reordered).distinct().map { if (it in reordered) visible.next() else it }
}

internal fun List<Metric>.moveCard(from: Int, to: Int): List<Metric> {
    if (from == to || from !in indices || to !in indices) return this
    return toMutableList().apply { add(to, removeAt(from)) }
}
