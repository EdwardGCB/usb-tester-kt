package inttelgo.app.usbtester.logic

data class GlucoseRecord(
    val index: Int,
    val value: Int,
    val timestamp: String,
    val isControl: Boolean
) {
    fun isRecent(): Boolean {
        return try {
            val recordTime = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                .parse(timestamp)?.time ?: 0L
            val currentTime = System.currentTimeMillis()
            val hoursSinceReading = (currentTime - recordTime) / (1000 * 60 * 60)
            hoursSinceReading <= 24
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Retorna cuántas horas han pasado desde la medición
     */
    fun getHoursAgo(): Long {
        return try {
            val recordTime = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                .parse(timestamp)?.time ?: 0L
            val currentTime = System.currentTimeMillis()
            (currentTime - recordTime) / (1000 * 60 * 60)
        } catch (e: Exception) {
            -1
        }
    }
}