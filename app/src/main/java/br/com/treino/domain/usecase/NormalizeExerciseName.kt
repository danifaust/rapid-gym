package br.com.treino.domain.usecase

import java.text.Normalizer
import java.util.Locale

/** Canonical Unicode normalization preserves accents and user-facing vocabulary. */
fun normalizeExerciseName(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFC)
    .replace(Regex("[\\s\\p{Z}]+"), " ")
    .trim()
    .lowercase(Locale.ROOT)
