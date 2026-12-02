package br.com.treino

import android.app.Application

class TreinoApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
