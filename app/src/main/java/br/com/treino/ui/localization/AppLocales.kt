package br.com.treino.ui.localization

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(val tag:String,val nativeName:String) {
    SYSTEM("",""), PORTUGUESE("pt-BR","Português (Brasil)"), ENGLISH("en","English"), SPANISH("es","Español");
    companion object { fun from(tag:String)=when(tag.substringBefore(',').substringBefore('-')) { "pt"->PORTUGUESE;"en"->ENGLISH;"es"->SPANISH;else->SYSTEM } }
}

/** Framework per-app locales on Android 13+, a persisted context override on Android 8–12. */
object AppLocales {
    private const val STORE="app_language"
    fun current(context:Context):AppLanguage {
        val tag=if(Build.VERSION.SDK_INT>=33) context.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
            else context.getSharedPreferences(STORE,Context.MODE_PRIVATE).getString("tag","").orEmpty()
        return AppLanguage.from(tag)
    }
    fun wrap(context:Context):Context {
        if(Build.VERSION.SDK_INT>=33)return context
        val language=current(context)
        if(language==AppLanguage.SYSTEM)return context
        val locale=Locale.forLanguageTag(language.tag)
        val config=Configuration(context.resources.configuration).apply { setLocales(LocaleList(locale)) }
        return context.createConfigurationContext(config)
    }
    fun select(activity:Activity,language:AppLanguage) {
        if(current(activity)==language)return
        if(Build.VERSION.SDK_INT>=33) activity.getSystemService(LocaleManager::class.java).applicationLocales=LocaleList.forLanguageTags(language.tag)
        else {
            activity.getSharedPreferences(STORE,Context.MODE_PRIVATE).edit().putString("tag",language.tag).apply()
            activity.recreate()
        }
    }
}
