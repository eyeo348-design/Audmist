package com.audmist.core

/** Under this the top of the sound is audibly lost. */
private const val FULL_RATE = 44_100

enum class MicKind(val label: String) {
    PHONE("مايك الموبايل"),
    WIRED("مايك السماعة السلك"),
    USB("مايك USB"),
    BLUETOOTH("مايك البلوتوث"),
    OTHER("مايك خارجي"),
}

/**
 * The way the sound really takes, as the system tells it. [deviceRate] is what
 * the microphone itself runs at, 0 when not told: the app may be handed more,
 * made up from less. [effects] are the system's own processing on the way.
 */
data class InputRoute(
    val kind: MicKind,
    val deviceRate: Int = 0,
    val effects: Boolean = false,
    /** A Bluetooth microphone is connected, used or not. */
    val bluetoothAround: Boolean = false,
)

/**
 * Why a recording would be worse than asked for: each is to be said and agreed
 * to before it starts. Empty when there is nothing of the kind, or nothing known.
 */
fun lowQuality(asked: Int, got: Int, route: InputRoute?): List<String> = buildList {
    if (got < asked) add("الميكروفون ما قبلش \u2066$asked Hz\u2069 وهيسجل على \u2066$got Hz\u2069")
    if (route == null) return@buildList
    if (route.kind == MicKind.BLUETOOTH) add("مايك البلوتوث صوته ضعيف، زي صوت المكالمات")
    if (route.deviceRate in 1 until minOf(asked, FULL_RATE)) {
        add("المايك نفسه شغال على \u2066${route.deviceRate} Hz\u2069 بس، والملف مش هيبقى أجود من كده")
    }
}

/** What else is worth knowing of the way the sound takes; nothing to agree to. */
fun routeNotes(route: InputRoute, processedAsked: Boolean): List<String> = buildList {
    add("المايك: ${route.kind.label}" + if (route.deviceRate > 0) " · \u2066${route.deviceRate} Hz\u2069" else "")
    if (route.bluetoothAround && route.kind != MicKind.BLUETOOTH) add("سماعة البلوتوث متوصلة بس مش هي اللي بتسجل")
    if (route.effects && !processedAsked) add("الموبايل بيعالج الصوت من عنده")
}
