package com.audmist.core

/** What the sound comes out of. Each has its own delay. */
enum class OutputKind { SPEAKER, WIRED, BLUETOOTH }

/** Where Android sends music when all of [connected] are there. */
fun musicOutput(connected: Collection<OutputKind>): OutputKind =
    connected.maxOrNull() ?: OutputKind.SPEAKER
