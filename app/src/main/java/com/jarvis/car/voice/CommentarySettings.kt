package com.jarvis.car.voice

data class CommentarySettings(
    val enabled: Boolean = true,
    val minIntervalSeconds: Int = 30,
    val maxIntervalSeconds: Int = 60
) {
    init {
        require(minIntervalSeconds > 0)
        require(maxIntervalSeconds >= minIntervalSeconds)
    }
}
