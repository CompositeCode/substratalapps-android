package com.substratalapps.hub.model

/**
 * Screens this app adds that aren't in the design package (Phase.PROPOSED). Hand-maintained;
 * scripts/gen_screen_catalog.py regenerates ScreenCatalog.kt and leaves this file alone.
 *
 * Empty: the Operations preview this list used to hold was removed to match the specs, which make
 * the Console (OPS, SEC, CFG, RPT, INT) web-only (PRODUCT-SPEC §2a, OPEN-QUESTIONS #27).
 */
object ProposedScreens {
    val all: List<ScreenSpec> = emptyList()
}
