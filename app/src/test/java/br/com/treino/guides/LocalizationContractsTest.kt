package br.com.treino.guides

import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import br.com.treino.R
import br.com.treino.domain.model.*
import br.com.treino.importexport.importer.*
import br.com.treino.importexport.schema.ImportedExercise
import br.com.treino.ui.guides.*
import br.com.treino.ui.localization.*
import br.com.treino.ui.programs.importJsonExample
import br.com.treino.ui.programs.importAiPrompt
import java.util.Locale
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=Application::class)
class LocalizationContractsTest {
    private val context get()=ApplicationProvider.getApplicationContext<Context>()
    @Test fun everyGuideHasAuthoredLocalizedInstructionsAndKeepsItsStableIdentityAndFrameGeometry() {
        val base=GuideCatalog.load(context)
        for(language in listOf("en","es")) {
            val translated=GuideCatalog.localized(context,language)
            assertEquals(base.byId.keys,translated.byId.keys)
            assertEquals(103,translated.entries.size)
            base.entries.zip(translated.entries).forEach { (old,new) ->
                assertEquals(old.name,new.originalName);assertEquals(old.group,new.group)
                old.variants.zip(new.variants).forEach { (a,b)->
                    assertEquals(a.regions,b.regions);assertEquals(a.atlas,b.atlas);assertEquals(a.static,b.static)
                    assertTrue(b.steps.size>=3);assertTrue(b.cues.isNotEmpty());assertTrue(b.muscles.isNotEmpty())
                    assertTrue((b.steps+b.cues+b.muscles+b.secondaryMuscles).none { it.isBlank() || it.contains("REVIEW") })
                }
            }
            val first=builtInExercises().first();val guide=translated.byId.getValue(first.id)
            assertEquals(guide.name,localizedExerciseName(first,guide))
            assertEquals("My own name",localizedExerciseName(first.copy(displayName="My own name"),guide))
            assertEquals(first.displayName,localizedExerciseName(first.copy(isCustom=true),guide))
        }
    }
    @Test fun localizedImportMatchesBuiltInsWithoutRewritingTheCatalogOrTrustingIncomingIds() {
        val seeds=builtInExercises();val names=GuideCatalog.importAliases(context);val matcher=ExerciseMatcher(names)
        val before=seeds.toList()
        val en=GuideCatalog.localized(context,"en").entries[20]
        assertEquals(seeds[20].id,matcher.match(ImportedExercise(en.name,"barbell","",emptyList()),seeds).automatic!!.id)
        assertEquals(before,seeds)
        val custom=seeds[20].copy(id=java.util.UUID.randomUUID(),displayName="My own exercise",normalizedName="my own exercise",isCustom=true)
        assertNull(matcher.match(ImportedExercise(en.name,"barbell","",emptyList()),listOf(custom)).automatic)
    }
    @Test fun copyableExampleParsesAndPromptsKeepTheExactJsonFieldNamesInEveryLanguage() {
        val parsed=ProgramParser().parse(importJsonExample)
        val exercises=parsed.workouts.single().exercises
        assertEquals(3,exercises[0].sets.size)
        assertEquals(listOf(12,10,10,8),exercises[1].sets.map { it.prescription.targetReps })
        assertEquals(30,exercises[2].sets.single().prescription.minDurationSeconds)
        for(tag in listOf("pt-BR","en","es")) {
            val localized=context.createConfigurationContext(Configuration(context.resources.configuration).apply {setLocale(Locale.forLanguageTag(tag))})
            val prompt=importAiPrompt(localized)
            listOf("schema_version","workouts","duration_seconds","rest_seconds","warmup","barbell","notes").forEach { assertTrue("$tag: $it",prompt.contains(it)) }
            assertTrue(prompt.contains(importJsonExample))
        }
    }
    @Test fun legacyLanguageSelectionPersistsAndWrapsColdContexts() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity=controller.get()
            AppLocales.select(activity,AppLanguage.ENGLISH)
            assertEquals(AppLanguage.ENGLISH,AppLocales.current(context))
            assertEquals("Settings",AppLocales.wrap(context).getString(R.string.settings))
            br.com.treino.data.timer.RestAlertStatus.record(context,R.string.rest_notification_title)
            assertTrue(br.com.treino.data.timer.RestAlertStatus.summary(context)!!.endsWith(AppLocales.wrap(context).getString(R.string.rest_notification_title)))
            AppLocales.select(activity,AppLanguage.SPANISH)
            assertEquals("Ajustes",AppLocales.wrap(context).getString(R.string.settings))
        } finally {context.getSharedPreferences("app_language",Context.MODE_PRIVATE).edit().clear().commit();controller.pause().stop().destroy()}
    }
    @Test @Config(sdk=[35]) fun modernSelectionUsesTheSystemPerAppLanguageAndSupportsRegionalTags() {
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity=controller.get();AppLocales.select(activity,AppLanguage.ENGLISH)
            assertEquals("en",context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags())
            assertEquals(AppLanguage.ENGLISH,AppLocales.current(context))
            assertEquals(AppLanguage.SPANISH,AppLanguage.from("es-MX"))
            AppLocales.select(activity,AppLanguage.SYSTEM)
            assertTrue(context.getSystemService(LocaleManager::class.java).applicationLocales.isEmpty)
        } finally {controller.pause().stop().destroy()}
    }
}
