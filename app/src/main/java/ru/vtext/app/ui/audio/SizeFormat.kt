package ru.vtext.app.ui.audio

/** Размер в удобном виде: «726 МБ», «1,2 ГБ». */
internal fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "0 МБ"
    bytes >= 1_073_741_824L -> "%.1f ГБ".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.0f МБ".format(bytes / 1_048_576.0)
    else -> "%.0f КБ".format(bytes / 1024.0)
}
