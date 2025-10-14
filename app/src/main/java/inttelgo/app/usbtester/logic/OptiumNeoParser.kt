package inttelgo.app.usbtester.logic

import android.util.Log

object OptiumNeoParser {
    private const val TAG = "OptiumNeoParser"

    /**
     * Estadísticas de los registros
     */
    data class RecordStats(
        val totalRecords: Int,
        val glucoseCount: Int,
        val glucoseControlCount: Int,
        val timeChangeCount: Int,
        val ketoneCount: Int,
        val otherCount: Int,
        val latestGlucose: GlucoseRecord? = null  // Medición más reciente
    )

    /**
     * Analiza un registro y retorna su tipo y datos
     */
    fun analyzeRecord(record: String): String {
        try {
            val fields = record.trim().split(",")
            if (fields.isEmpty()) return "Registro vacío"

            val recordType = fields[0].toIntOrNull() ?: return "Tipo desconocido"

            return when (recordType) {
                RecordType.GLUCOSE -> {
                    val glucoseRecord = parseGlucoseRecord(record)
                    if (glucoseRecord != null) {
                        "GLUCOSA: ${glucoseRecord.timestamp} - ${glucoseRecord.value} mg/dL" +
                                if (glucoseRecord.isControl) " (CONTROL)" else ""
                    } else {
                        "Glucosa con error de formato"
                    }
                }
                RecordType.TIME_CHANGE -> {
                    val timeChange = parseTimeChangeRecord(record)
                    if (timeChange != null) {
                        "CAMBIO DE HORA: ${timeChange.fromTimestamp} -> ${timeChange.toTimestamp}"
                    } else {
                        "Cambio de hora con error"
                    }
                }
                RecordType.KETONE -> "CETONA (índice ${fields.getOrNull(1)})"
                RecordType.INSULIN -> "INSULINA (índice ${fields.getOrNull(1)})"
                RecordType.BASAL_TITRATION -> "TITULACIÓN BASAL (índice ${fields.getOrNull(1)})"
                else -> "Tipo $recordType desconocido (índice ${fields.getOrNull(1)})"
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error analizando registro: $record", e)
            return "Error: ${e.message}"
        }
    }

    /**
     * Parsea un registro de glucosa
     */
    fun parseGlucoseRecord(record: String): GlucoseRecord? {
        try {
            val fields = record.trim().split(",")

            if (fields.size < 11 || fields[0] != "7") {
                return null
            }

            val index = fields[1].toIntOrNull() ?: return null
            val month = fields[2].toIntOrNull() ?: return null
            val day = fields[3].toIntOrNull() ?: return null
            val year = 2000 + (fields[4].toIntOrNull() ?: return null)
            val hour = fields[5].toIntOrNull() ?: return null
            val minute = fields[6].toIntOrNull() ?: return null
            val valueStr = fields[8]
            val isControl = fields[10].trim() == "1"

            val value = when (valueStr) {
                "HI" -> 501
                "LO" -> 19
                else -> valueStr.toIntOrNull() ?: return null
            }

            val timestamp = String.format(
                "%04d-%02d-%02d %02d:%02d",
                year, month, day, hour, minute
            )

            return GlucoseRecord(index, value, timestamp, isControl)

        } catch (e: Exception) {
            Log.e(TAG, "Error parsing glucose record: $record", e)
            return null
        }
    }

    /**
     * Parsea un registro de cambio de tiempo
     */
    fun parseTimeChangeRecord(record: String): TimeChangeRecord? {
        try {
            val fields = record.trim().split(",")

            if (fields.size < 13 || fields[0] != "6") {
                return null
            }

            val index = fields[1].toIntOrNull() ?: return null

            val toMonth = fields[2].toIntOrNull() ?: return null
            val toDay = fields[3].toIntOrNull() ?: return null
            val toYear = 2000 + (fields[4].toIntOrNull() ?: return null)
            val toHour = fields[5].toIntOrNull() ?: return null
            val toMin = fields[6].toIntOrNull() ?: return null

            val valid = fields[7] == "1"

            val fromMonth = fields[8].toIntOrNull() ?: return null
            val fromDay = fields[9].toIntOrNull() ?: return null
            val fromYear = 2000 + (fields[10].toIntOrNull() ?: return null)
            val fromHour = fields[11].toIntOrNull() ?: return null
            val fromMin = fields[12].toIntOrNull() ?: return null

            val toTimestamp = String.format(
                "%04d-%02d-%02d %02d:%02d",
                toYear, toMonth, toDay, toHour, toMin
            )

            val fromTimestamp = String.format(
                "%04d-%02d-%02d %02d:%02d",
                fromYear, fromMonth, fromDay, fromHour, fromMin
            )

            return TimeChangeRecord(index, fromTimestamp, toTimestamp, valid)

        } catch (e: Exception) {
            Log.e(TAG, "Error parsing time change record: $record", e)
            return null
        }
    }

    /**
     * Analiza todos los registros y retorna estadísticas
     */
    fun analyzeAllRecords(records: List<String>): RecordStats {
        var glucoseCount = 0
        var glucoseControlCount = 0
        var timeChangeCount = 0
        var ketoneCount = 0
        var otherCount = 0
        var latestGlucoseRecord: GlucoseRecord? = null

        records.forEach { record ->
            val fields = record.trim().split(",")
            if (fields.isNotEmpty()) {
                when (fields[0].toIntOrNull()) {
                    RecordType.GLUCOSE -> {
                        val glucoseRecord = parseGlucoseRecord(record)
                        if (glucoseRecord != null) {
                            // Actualizar la medición más reciente
                            if (latestGlucoseRecord == null ||
                                glucoseRecord.timestamp > latestGlucoseRecord.timestamp) {
                                latestGlucoseRecord = glucoseRecord
                            }

                            if (glucoseRecord.isControl) {
                                glucoseControlCount++
                            } else {
                                glucoseCount++
                            }
                        }
                    }
                    RecordType.TIME_CHANGE -> timeChangeCount++
                    RecordType.KETONE -> ketoneCount++
                    else -> otherCount++
                }
            }
        }

        return RecordStats(
            totalRecords = records.size,
            glucoseCount = glucoseCount,
            glucoseControlCount = glucoseControlCount,
            timeChangeCount = timeChangeCount,
            ketoneCount = ketoneCount,
            otherCount = otherCount,
            latestGlucose = latestGlucoseRecord
        )
    }

    /**
     * Obtiene solo las mediciones de glucosa (sin controles ni otros tipos)
     */
    fun getGlucoseRecords(records: List<String>, includeControls: Boolean = true): List<GlucoseRecord> {
        val glucoseRecords = mutableListOf<GlucoseRecord>()

        records.forEach { record ->
            val glucoseRecord = parseGlucoseRecord(record)
            if (glucoseRecord != null) {
                if (includeControls || !glucoseRecord.isControl) {
                    glucoseRecords.add(glucoseRecord)
                }
            }
        }

        // Ordenar por fecha (más reciente primero)
        return glucoseRecords.sortedByDescending { it.timestamp }
    }

    /**
     * Obtiene la medición más reciente que cumpla los criterios
     */
    fun getMostRecentValidReading(
        records: List<String>,
        maxHoursOld: Long = 168, // 7 días por defecto
        includeControls: Boolean = true
    ): GlucoseRecord? {
        val glucoseRecords = getGlucoseRecords(records, includeControls)

        return glucoseRecords.firstOrNull { record ->
            val hoursAgo = record.getHoursAgo()
            hoursAgo >= 0 && hoursAgo <= maxHoursOld
        }
    }
}