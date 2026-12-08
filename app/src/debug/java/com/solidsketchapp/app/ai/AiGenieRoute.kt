package com.solidsketchapp.app.ai

/** When the Genie bundle loads by itself (owner 2026-12-09): once per app run, in the background, never while it is already running. */
object AiGenieRoute {
    fun shouldAutoStart(genieBundle: Boolean, state: String, running: Boolean): Boolean = genieBundle && !running && state == "idle"
    /** The chat's Send is open once the Genie model is ready; before that only the /genie fallback. */
    fun ready(state: String) = state == "ready"
}
