package br.com.treino.ui.guides

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import br.com.treino.domain.model.Exercise
import br.com.treino.domain.usecase.normalizeExerciseName
import java.util.UUID
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class GuideRegion(val left: Float, val top: Float, val right: Float, val bottom: Float)

@Serializable
data class GuideVariant(
    val key: String,
    val title: String,
    val steps: List<String>,
    val cues: List<String>,
    val note: String = "",
    val static: Boolean = false,
    val atlas: String = "",
    val regions: List<GuideRegion> = emptyList(),
    val secondaryMuscles: List<String> = emptyList(),
    val source: String,
    val muscles: List<String> = emptyList(),
) {
    val frameCount: Int get() = regions.size
}

@Serializable
data class ExerciseGuide(
    val id: String,
    val name: String,
    val equipment: String,
    val equipmentLabel: String,
    val group: String,
    val equipmentTags: List<String> = emptyList(),
    val aliases: List<String>,
    val variants: List<GuideVariant>,
    val originalName: String = name,
    val groupLabel: String = group,
)

@Serializable
private data class LocalizedGuideContent(val texts:Map<String,String>,val variants:Map<String,LocalizedGuideVariant>)
@Serializable
private data class LocalizedGuideVariant(val steps:List<String>,val cues:List<String>,val note:String="")

@Serializable
data class GuideCatalog(val version: Int, val sourceRevision: String, val entries: List<ExerciseGuide>) {
    val byId: Map<UUID, ExerciseGuide> by lazy { entries.associateBy { UUID.fromString(it.id) } }
    companion object {
        private val localized=mutableMapOf<String,GuideCatalog>()
        @Synchronized fun localized(context:Context,language:String):GuideCatalog {
            if(language !in setOf("en","es"))return load(context)
            return localized.getOrPut(language) {
                val content=Json.decodeFromString<LocalizedGuideContent>(context.assets.open("exercise_guides/locales/$language.json").bufferedReader().use { it.readText() })
                fun text(value:String)=content.texts.getValue(value)
                load(context).copy(entries=load(context).entries.map { e -> e.copy(name=text(e.name),groupLabel=text(e.group),equipmentLabel=text(e.equipmentLabel),
                    variants=e.variants.map { v ->
                        val details=content.variants.getValue("${e.id}:${v.key}")
                        v.copy(title=text(v.title),steps=details.steps,cues=details.cues,note=details.note,muscles=v.muscles.map(::text),secondaryMuscles=v.secondaryMuscles.map(::text))
                    }) })
            }
        }
        fun importAliases(context:Context):Map<UUID,List<String>> {
            val languages=listOf(load(context),localized(context,"en"),localized(context,"es"))
            return languages.flatMap { it.entries }.groupBy { UUID.fromString(it.id) }.mapValues { (_,entries)-> entries.flatMap { listOf(it.name)+it.aliases }.distinct() }
        }
        @Volatile private var cached: GuideCatalog? = null
        @Synchronized fun load(context: Context): GuideCatalog = cached ?: Json.decodeFromString<GuideCatalog>(
            context.assets.open("exercise_guides/catalog.json").bufferedReader().use { it.readText() }
        ).also { cached = it }
    }
}

/** Shared immutable bundled content; no database writes or name-based automatic associations. */
@Composable
fun rememberExerciseGuides(): Map<UUID, ExerciseGuide> {
    val context = LocalContext.current.applicationContext
    val language=androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val guides by produceState<Map<UUID, ExerciseGuide>>(emptyMap(), context,language) {
        value = withContext(Dispatchers.IO) { GuideCatalog.localized(context,language).byId }
    }
    return guides
}

fun matchesGuideQuery(exercise: Exercise, guide: ExerciseGuide?, query: String): Boolean {
    fun searchableText(value: String) = Normalizer.normalize(normalizeExerciseName(value), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    val words = searchableText(query).split(' ').filter { it.isNotBlank() }
    val searchable = searchableText(listOf(exercise.displayName, exercise.equipment,
        guide?.name.orEmpty(),guide?.originalName.orEmpty(),guide?.equipmentLabel.orEmpty(), guide?.group.orEmpty(),guide?.groupLabel.orEmpty(), guide?.variants?.flatMap { it.muscles + it.secondaryMuscles }?.joinToString(" ").orEmpty(), guide?.aliases?.joinToString(" ").orEmpty(),
        exercise.aliases.joinToString(" ") { it.alias }).joinToString(" "))
    return words.all { it in searchable }
}

fun localizedExerciseName(exercise:Exercise,guide:ExerciseGuide?) =
    if(!exercise.isCustom && guide!=null && exercise.displayName==guide.originalName)guide.name else exercise.displayName

@Composable
fun guideEquipmentName(code:String):String {
    val resource=when(code) {
    "machine"->br.com.treino.R.string.equipment_machine;"cable"->br.com.treino.R.string.equipment_cable
    "dumbbell"->br.com.treino.R.string.equipment_dumbbell;"barbell"->br.com.treino.R.string.equipment_barbell
    "bodyweight"->br.com.treino.R.string.equipment_bodyweight;"treadmill"->br.com.treino.R.string.equipment_treadmill
    "bike"->br.com.treino.R.string.equipment_bike;"elliptical"->br.com.treino.R.string.equipment_elliptical
    else->null
    }
    return resource?.let { androidx.compose.ui.res.stringResource(it) } ?: code
}
@Composable
fun guideGroupName(group:String):String {
    val resource=when(group) {
    "Peito"->br.com.treino.R.string.group_chest;"Costas"->br.com.treino.R.string.group_back
    "Ombros"->br.com.treino.R.string.group_shoulders;"Braços"->br.com.treino.R.string.group_arms
    "Pernas"->br.com.treino.R.string.group_legs;"Abdômen"->br.com.treino.R.string.group_abs
    "Cardio"->br.com.treino.R.string.group_cardio;"Alongamentos"->br.com.treino.R.string.group_stretching
    else->null
    }
    return resource?.let { androidx.compose.ui.res.stringResource(it) } ?: group
}
