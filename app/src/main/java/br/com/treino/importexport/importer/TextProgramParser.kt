package br.com.treino.importexport.importer

import br.com.treino.domain.model.*
import br.com.treino.importexport.schema.*

/** Conservative grammar: unrecognized or incomplete lines are returned as errors, never guessed. */
class TextProgramParser {
    private val repetitions = Regex("^(\\d{1,3})\\s*[x×]\\s*(\\d+)(?:\\s*[-–]\\s*(\\d+))?(?:\\s+(\\d+)\\s*s)?$", RegexOption.IGNORE_CASE)
    private val duration = Regex("^(\\d+)(?:\\s*[-–]\\s*(\\d+))?\\s*(min|s)$", RegexOption.IGNORE_CASE)
    private val rest = Regex("^(\\d+)\\s*s$", RegexOption.IGNORE_CASE)
    private val header = Regex("^Treino\\s+.+$", RegexOption.IGNORE_CASE)
    private data class Line(val number: Int, val text: String)
    fun parse(input: String): ImportedProgram {
        if (input.toByteArray(Charsets.UTF_8).size > MAX_PROGRAM_BYTES) throw ImportValidationException(ImportIssue.TOO_LARGE)
        val lines = input.removePrefix("\uFEFF").lineSequence().mapIndexedNotNull { index, line ->
            line.trim().takeIf { it.isNotEmpty() }?.let { Line(index + 1, it.removePrefix("• ").replace(Regex("^\\d+[.)]\\s+"), "")) }
        }.toList()
        fun invalid(index: Int): Nothing = throw ImportValidationException(ImportIssue.INVALID_CONTENT, "linha ${lines.getOrNull(index)?.number ?: 1}")
        if (lines.isEmpty()) invalid(0)
        var index = 0
        var programName = lines.first().text
        if (programName.startsWith("Programa:", true)) { programName = programName.substringAfter(':').trim(); index++ }
        else if (lines.size > 1 && header.matches(lines[0].text) && header.matches(lines[1].text)) index++
        if (programName.isBlank() || programName.length > 300) invalid(0)
        val workouts = mutableListOf<ImportedWorkout>()
        var exerciseCount = 0
        var setCount = 0
        while (index < lines.size) {
            if (!header.matches(lines[index].text)) invalid(index)
            val workoutName = lines[index++].text
            if (workoutName.length > 300 || workouts.size >= 100) invalid(index - 1)
            val exercises = mutableListOf<ImportedWorkoutExercise>()
            while (index < lines.size && !header.matches(lines[index].text)) {
                val source = index
                var name = lines[index++].text
                var specification: String? = null
                val tokens = name.indices.filter { name[it].isWhitespace() }
                for (split in tokens) {
                    val candidate = name.substring(split).trim()
                    if (repetitions.matches(candidate) || duration.matches(candidate)) {
                        specification = candidate; name = name.substring(0, split).trim(); break
                    }
                }
                if (specification == null) {
                    if (index >= lines.size || header.matches(lines[index].text)) invalid(source)
                    specification = lines[index++].text
                }
                var equipment = ""
                val parts = name.split(Regex("\\s+[-—]\\s+"))
                if (parts.size > 2) invalid(source)
                if (parts.size == 2) {
                    name = parts[0]
                    equipment = when (parts[1].lowercase()) {
                        "halter", "halteres", "dumbbell" -> "dumbbell"
                        "máquina", "maquina", "machine" -> "machine"
                        "cabo", "polia", "cable" -> "cable"
                        "barra", "barbell" -> "barbell"
                        "esteira", "treadmill" -> "treadmill"
                        else -> parts[1]
                    }
                }
                if (name.isBlank() || name.length > 300 || equipment.length > 300) invalid(source)
                val reps = repetitions.matchEntire(specification)
                val time = duration.matchEntire(specification)
                val sets: List<ImportedSet>
                val restSeconds: Int
                try {
                    if (reps != null) {
                        val count = reps.groupValues[1].toInt()
                        if (count !in 1..100) invalid(source)
                        val lower = reps.groupValues[2].toInt()
                        val upper = reps.groupValues[3].toIntOrNull()
                        val target = if (upper == null) SetPrescription(targetReps = lower) else SetPrescription(minReps = lower, maxReps = upper)
                        target.validate()
                        restSeconds = reps.groupValues[4].toIntOrNull() ?: run {
                            val following = lines.getOrNull(index)?.text?.let { rest.matchEntire(it) } ?: invalid(source)
                            index++; following.groupValues[1].toInt()
                        }
                        if (restSeconds !in 0..86400) invalid(source)
                        sets = List(count) { ImportedSet(SetType.WORKING, target) }
                    } else if (time != null) {
                        val factor = if (time.groupValues[3].equals("min", true)) 60 else 1
                        val lower = Math.multiplyExact(time.groupValues[1].toInt(), factor)
                        val upper = Math.multiplyExact(time.groupValues[2].toIntOrNull() ?: time.groupValues[1].toInt(), factor)
                        val target = SetPrescription(minDurationSeconds = lower, maxDurationSeconds = upper)
                        target.validate(); sets = listOf(ImportedSet(SetType.WORKING, target)); restSeconds = 0
                    } else invalid(source)
                } catch (error: ImportValidationException) { throw error
                } catch (_: Exception) { invalid(source) }
                exerciseCount++; setCount += sets.size
                if (exerciseCount > 1000 || setCount > 10_000) invalid(source)
                exercises += ImportedWorkoutExercise(ImportedExercise(name, equipment, "", emptyList()), "", restSeconds, sets)
            }
            if (exercises.isEmpty()) invalid(index - 1)
            workouts += ImportedWorkout(workoutName, exercises)
        }
        return ImportedProgram(programName, "", workouts)
    }
}
