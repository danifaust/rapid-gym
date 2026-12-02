package br.com.treino.guides

import android.app.Application
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import br.com.treino.domain.model.builtInExercises
import br.com.treino.importexport.importer.ProgramParser
import br.com.treino.ui.guides.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExerciseCatalogTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val catalog get() = GuideCatalog.load(context)

    @Test fun expandedGuidesKeepTheOriginalAbcAndAllPreviousIdentities() {
        val seeds = builtInExercises()
        assertEquals(103, seeds.size)
        assertEquals(seeds.map { it.id }.toSet(), catalog.byId.keys)
        assertEquals(103, catalog.entries.size)
        val abc = ProgramParser().parse(File("../fixtures/treino-abc.program.v1.json").readText())
            .workouts.flatMap { it.exercises }.map { it.exercise.name to it.exercise.equipment }.distinct()
        assertEquals(abc, seeds.take(20).map { it.displayName to it.equipment })
        val previous=Json.parseToJsonElement(File("../fixtures/exercise-identities-0.10.2.json").readText()).jsonArray
        assertEquals(101,previous.size)
        previous.forEachIndexed { index,item ->
            val old=item.jsonObject;val seed=seeds[index]
            assertEquals(old.getValue("id").jsonPrimitive.content,seed.id.toString())
            assertEquals(old.getValue("name").jsonPrimitive.content,seed.displayName)
            assertEquals(old.getValue("equipment").jsonPrimitive.content,seed.equipment)
        }
        abc.forEach { (name, equipment) ->
            val id = UUID.nameUUIDFromBytes("treino:builtin:v1:$name:$equipment".toByteArray(Charsets.UTF_8))
            assertEquals(name, catalog.byId.getValue(id).name)
        }
        val custom = seeds.first().copy(id = UUID.randomUUID(), isCustom = true)
        assertNull(catalog.byId[custom.id])
        assertEquals(8, catalog.entries.map { it.group }.distinct().size)
        assertEquals(106, catalog.entries.sumOf { it.variants.size })
    }

    @Test fun everyOfflineAtlasDecodesAndMatchesItsOriginalHash() {
        val provenance = Json.parseToJsonElement(context.assets.open("exercise_guides/asset-provenance.json")
            .bufferedReader().use { it.readText() }).jsonObject
        assertEquals(catalog.sourceRevision, provenance.getValue("revision").jsonPrimitive.content)
        val listed = provenance.getValue("images").jsonArray.associate { item ->
            val obj = item.jsonObject
            obj.getValue("path").jsonPrimitive.content to obj.getValue("sha256").jsonPrimitive.content
        }
        val used = catalog.entries.flatMap { it.variants }.map { it.atlas }.toSet()
        assertEquals(used, listed.keys)
        assertEquals(55, used.size)
        listed.forEach { (path, hash) ->
            val bytes = context.assets.open(path).use { it.readBytes() }
            assertEquals(path, hash, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertNotNull(path, image)
            assertTrue(path, image.width >= 1024 && image.height >= 1024)
            val atlasNumber=path.substringAfter("atlas-", "").substringBefore('.').toIntOrNull()
            if(atlasNumber!=null && atlasNumber>=30) {
                val metadata=provenance.getValue("images").jsonArray.map { it.jsonObject }.first { it.getValue("path").jsonPrimitive.content==path }
                if((metadata["rows"]?.jsonPrimitive?.int ?: 2)>1) {
                val split=(metadata.getValue("rowSplit").jsonPrimitive.double*image.height).toInt()
                val crossing=(0 until image.width).count { x ->
                    val pixel=image.getPixel(x,split)
                    maxOf(android.graphics.Color.red(pixel),android.graphics.Color.green(pixel),android.graphics.Color.blue(pixel))>105
                }
                assertTrue("$path splits through another exercise ($crossing pixels)",crossing<=5)
                }
            }
            image.recycle()
        }
        assertTrue(context.assets.open("exercise_guides/ARTWORK.md").bufferedReader().use { it.readText() }.contains("approved by the user"))
        assertTrue(context.assets.list("exercise_guides/images").isNullOrEmpty())
    }

    @Test fun variantsHaveCompleteInstructionsAndHonestMotion() {
        catalog.entries.forEach { guide ->
            assertTrue(guide.name, guide.aliases.isNotEmpty())
            guide.variants.forEach { variant ->
                assertTrue(variant.title, variant.steps.size >= 3 && variant.steps.none { it.isBlank() })
                assertTrue(variant.title, variant.cues.isNotEmpty())
                assertTrue(variant.title, variant.muscles.isNotEmpty())
                assertTrue(variant.title, variant.secondaryMuscles.isNotEmpty())
                assertEquals("treino-original-ai", variant.source)
                assertTrue(variant.title, variant.atlas.startsWith("exercise_guides/anatomy/"))
                assertEquals(if (variant.static) 1 else 2, variant.frameCount)
                variant.regions.forEach { r ->
                    assertTrue(variant.title, r.left >= 0 && r.top >= 0 && r.right <= 1 && r.bottom <= 1)
                    assertTrue(variant.title, r.right > r.left && r.bottom > r.top)
                }
                if(!variant.static) {
                    val first=variant.regions[0]; val second=variant.regions[1]
                    assertTrue(variant.title, first.right <= second.left)
                    assertEquals(first.top, second.top, .001f)
                    assertEquals(first.bottom, second.bottom, .001f)
                }
                assertEquals(variant.title, (variant.title in listOf("Prancha","Prancha lateral","Agachamento isométrico na parede") || guide.group=="Alongamentos"), variant.static)
            }
        }
        assertEquals(listOf(0, 1), exerciseAnimationSequence(2))
        assertEquals(203, catalog.entries.sumOf { e -> e.variants.sumOf { it.frameCount } })
    }

    @Test fun searchCombinesPortugueseAliasesEquipmentAndMultipleWords() {
        val seeds = builtInExercises()
        fun matches(query: String) = seeds.filter { matchesGuideQuery(it, catalog.byId[it.id], query) }.map { it.displayName }
        assertTrue(matches("incline dumbbell").contains("Supino 30° Bilateral"))
        assertTrue(matches("abdomen prancha").contains("Prancha"))
        assertEquals(listOf("Leg Press Horizontal"), matches("leg horizontal"))
        assertTrue(matches("dorsais").contains("Pulley Frente Neutra Aberta"))
        assertTrue(matches("xyzunknown").isEmpty())
        assertEquals(103, matches("").size)
        mapOf("terra barra hexagonal" to "Levantamento terra com barra hexagonal",
            "stiff unilateral" to "Stiff unilateral com halteres", "mesa flexora" to "Mesa flexora deitada",
            "panturrilha sentada" to "Panturrilha sentada na máquina", "ponte unilateral" to "Ponte de glúteos unilateral no solo",
            "abdominal remador" to "Abdominal remador", "abdominal twist" to "Abdominal twist sentado",
            "puxada frente supinada" to "Puxada frente supinada na polia", "remada unilateral polia" to "Remada unilateral na polia",
            "rosca biceps barra w" to "Rosca direta com barra W", "abdominal supra pes para cima" to "Abdominal supra com pernas elevadas",
            "agachamento back" to "Agachamento hack na máquina", "triceps testa barra w" to "Tríceps testa com barra W",
            "sit up" to "Abdominal sit-up", "abdominal infra" to "Elevação de pernas deitado",
            "cadeira extensora" to "Banco Extensor", "abducao maquina" to "Banco Abdutor",
            "bike" to "Bicicleta ergométrica").forEach { (query,name) -> assertTrue("$query → $name", name in matches(query)) }
        assertFalse(matches("mesa flexora").contains("Banco Flexor"))
        assertFalse(matches("panturrilha sentada").contains("Panturrilha em pé na máquina"))
        assertFalse(matches("triceps testa barra w").contains("Tríceps testa com barra"))
        assertEquals(listOf("Supino com barra e quadril elevado"),matches("supino elevação quadril"))
        assertEquals(listOf("Rotação externa de ombro deitado com halter"),matches("manguito"))
        assertEquals(listOf("Agachamento isométrico na parede"),matches("cadeirinha"))
    }
}
