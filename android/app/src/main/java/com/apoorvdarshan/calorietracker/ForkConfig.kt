package com.apoorvdarshan.calorietracker

/**
 * Switches for this fork (BulkHealt), which is based on Fud AI by Apoorv Darshan (MIT).
 *
 * The upstream app talks to services that its author runs at fud-ai.app and sells plans
 * through RevenueCat. A fork must not send its users to someone else's servers or products,
 * so every one of those features is off here. The code stays in place, unreachable, so that
 * upstream fixes keep merging cleanly until it is deleted for good.
 *
 * AI works on the phone (downloaded Gemma models) or with the user's own API key.
 */
object ForkConfig {
    /** Hosted AI, its live voice, plans, credits and the paywall (fud-ai.app + RevenueCat). */
    const val HOSTED_SERVICES = false

    /** The 18+ Weekly Challenge leaderboard (fud-ai.app/api/challenge). */
    const val WEEKLY_CHALLENGE = false

    /** Workouts tab: bulkprogram logs training; its illustrations come from the author's CDN. */
    const val WORKOUTS = false

    /** Meal links on fud-ai.app (short links and the /add-meal deep link). Plain-text sharing stays. */
    const val MEAL_SHARE_LINKS = false
}
