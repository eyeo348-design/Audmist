package com.audmist.core

/** What to do when the microphone is wanted. */
enum class MicStep {
    /** Allowed: record. */
    RECORD,

    /** Ask Android straight away: the tap on record says why. */
    ASK,

    /** Refused once: say what the microphone is for before asking again. */
    EXPLAIN,

    /** Android shows no more questions: only its settings can allow it. */
    SEND_TO_SETTINGS,
}

/**
 * [rationale] is Android's "refused once, may ask again". It is also false
 * before the first question, so [refused], remembered by the app, tells those
 * two apart.
 */
fun micStep(granted: Boolean, rationale: Boolean, refused: Boolean): MicStep = when {
    granted -> MicStep.RECORD
    rationale -> MicStep.EXPLAIN
    refused -> MicStep.SEND_TO_SETTINGS
    else -> MicStep.ASK
}
