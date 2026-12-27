package com.rafa.audiodsp

/**
 * Memetakan dan menginterpolasi 30 band kurva UI ke jumlah band EQ hardware
 * DynamicsProcessing (bisa lebih sedikit atau lebih banyak dari 30 band).
 */
object EqBandMapper {

    fun mapToHardwareBands(sourceGains: List<Float>, targetBandCount: Int): List<Float> {
        if (sourceGains.isEmpty() || targetBandCount <= 0) return emptyList()
        val safeGains = EqSettings.normalizeGains(sourceGains)
        if (targetBandCount == 1) {
            return listOf(safeGains.average().toFloat().coerceIn(EQ_MIN_DB, EQ_MAX_DB))
        }
        if (safeGains.size == targetBandCount) return safeGains

        return List(targetBandCount) { targetIndex ->
            val sourcePos = targetIndex.toFloat() * (safeGains.size - 1) / (targetBandCount - 1)
            val lowerIndex = sourcePos.toInt().coerceIn(0, safeGains.size - 1)
            val upperIndex = (lowerIndex + 1).coerceAtMost(safeGains.size - 1)
            val fraction = sourcePos - lowerIndex

            val lowerGain = safeGains[lowerIndex]
            val upperGain = safeGains[upperIndex]
            (lowerGain + (upperGain - lowerGain) * fraction).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
        }
    }
}
