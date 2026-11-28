package com.supernova.meydan.ui.player

import com.supernova.meydan.data.local.VenueQuery

/** The current search + filters, shared by Search results (05) and Filters (06). */
object SearchState {
    var query = VenueQuery()

    fun reset() {
        query = VenueQuery()
    }

    /** Filters chosen (not counting the search text or sort), for the Filters chip label. */
    val activeFilterCount: Int
        get() = listOf(
            query.sports.isNotEmpty(), query.minPrice != null || query.maxPrice != null,
            query.facilities.isNotEmpty(), query.timeBand != null,
        ).count { it }
}
