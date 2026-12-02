package br.com.treino.domain.model

/** One reviewed prescription, independently applied to today's snapshot and optionally its template. */
data class SessionExerciseAddition(val sets: Int,val prescription: SetPrescription,val restSeconds: Int) {
    fun validate() {
        require(sets in 1..100)
        prescription.validate()
        require(restSeconds in 0..86400)
        require(listOfNotNull(prescription.minReps,prescription.maxReps,prescription.targetReps).all { it<=10000 })
        require(listOfNotNull(prescription.minDurationSeconds,prescription.maxDurationSeconds).all { it<=86400 })
    }
}
