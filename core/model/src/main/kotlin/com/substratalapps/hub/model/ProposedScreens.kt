package com.substratalapps.hub.model

/**
 * Screens this app adds that aren't in the design package (Phase.PROPOSED). Hand-maintained;
 * scripts/gen_screen_catalog.py regenerates ScreenCatalog.kt and leaves this file alone.
 */
object ProposedScreens {
    val all: List<ScreenSpec> = listOf(
        ScreenSpec(
            id = "OPS-01", title = "Overview", domain = "OPS", route = "/ops",
            archetype = Archetype.DASHBOARD, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Health of each component, 24-hour traffic, error rate and p95 latency, firing alarms, queue backlog, budget and the deployed release.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#43", "#44", "#47"),
        ),
        ScreenSpec(
            id = "OPS-02", title = "Traffic & latency", domain = "OPS", route = "/ops/traffic",
            archetype = Archetype.DASHBOARD, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Requests and p50/p95/p99 latency by route over 1h, 24h, 7d and 30d, against the NFR targets.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#43", "#44"),
        ),
        ScreenSpec(
            id = "OPS-03", title = "Errors", domain = "OPS", route = "/ops/errors",
            archetype = Archetype.TABLE, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "4xx and 5xx by route and error code, with recent 5xx samples linked by request id.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#43"),
        ),
        ScreenSpec(
            id = "OPS-04", title = "Usage", domain = "OPS", route = "/ops/usage",
            archetype = Archetype.TABLE, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Requests, errors and 429s by Application, API key and route, with 90 days of daily history.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#44"),
        ),
        ScreenSpec(
            id = "OPS-05", title = "Jobs & delivery", domain = "OPS", route = "/ops/jobs",
            archetype = Archetype.DASHBOARD, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Webhook and push delivery health, dead-letter queue depth, and scheduled job runs.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#45", "#46"),
        ),
        ScreenSpec(
            id = "OPS-06", title = "Alerts", domain = "OPS", route = "/ops/alerts",
            archetype = Archetype.LIST, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Firing and resolved alarms, acknowledgement, and alert thresholds.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#47"),
        ),
        ScreenSpec(
            id = "OPS-07", title = "Security events", domain = "OPS", route = "/ops/security",
            archetype = Archetype.TABLE, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Failed sign-ins, lockouts, refresh-token reuse, 401/403 spikes and rate-limit hits.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#43", "#47"),
        ),
        ScreenSpec(
            id = "OPS-08", title = "Configuration", domain = "OPS", route = "/ops/config",
            archetype = Archetype.SETTINGS, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Feature flags, rate-limit defaults and per-key overrides, CORS origins, maintenance mode and staff MFA policy.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#48", "#49", "#50"),
        ),
        ScreenSpec(
            id = "OPS-09", title = "Integrations", domain = "OPS", route = "/ops/integrations",
            archetype = Archetype.LIST, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Alert destinations, the MCP server and agent keys, and links to external consoles.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#47"),
        ),
        ScreenSpec(
            id = "OPS-10", title = "Cost", domain = "OPS", route = "/ops/cost",
            archetype = Archetype.DASHBOARD, phase = Phase.PROPOSED, section = Section.OPERATIONS,
            purpose = "Month-to-date AWS spend against the warn and hard budgets, forecast and anomalies.",
            who = "operations.view (proposed, API issue #47)",
            operations = listOf(),
            apiGaps = listOf("#47"),
        ),
    )
}
