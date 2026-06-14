package org.dsqrwym.localload.util

/**
 * 格式化百分比，例如：0.7359 -> "73.59%"
 */
internal fun Double.toPercentDisplay(): String {
    return "${(this * 100).roundToDisplay()}%"
}

/**
 * 格式化持续时间（毫秒 -> 秒），例如：30110 -> "30.11 s"
 */
internal fun Long.toDurationDisplay(): String {
    return "${(this / 1000.0).roundToDisplay()} s"
}

/**
 * 格式化字节数为可读的单位，例如：1048576 -> "1 MB"
 */
internal fun Long.toBytesDisplay(): String {
    val units = listOf("B", "KB", "MB", "GB", "TB")

    var value = this.toDouble()
    var index = 0

    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }

    return "${value.roundToDisplay()} ${units[index]}"
}
