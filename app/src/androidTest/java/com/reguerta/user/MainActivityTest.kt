package com.reguerta.user

import androidx.test.core.app.ActivityScenario
import androidx.test.uiautomator.UiAutomatorTestScope
import androidx.test.uiautomator.uiAutomator
import com.reguerta.data.firebase.firestore.FirestoreEnvironment
import com.reguerta.data.firebase.firestore.FirestoreManager
import com.reguerta.testutils.ReguertaAndroidTest
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.Test

@HiltAndroidTest
class MainActivityTest : ReguertaAndroidTest() {
    @Test
    fun firstScreenIsDisplayed() = withMainActivity {
        onElement { text?.toString() == "La RegÜerta" }
        onElement { text?.toString() == "Entrar a la app" }
    }

    @Test
    fun loginScreenIsDisplayed() = withMainActivity {
        onElement { text?.toString() == "Entrar a la app" }.click()
        onElement { text?.toString() == "Introduce tus credenciales" }
        onElement { text?.toString() == "Iniciar sesión" }
    }

    private fun withMainActivity(checkScreen: UiAutomatorTestScope.() -> Unit) {
        // HiltTestApplication replaces ReguertaApp, which normally selects the environment before launch.
        val previousEnvironment = FirestoreManager.currentEnvironment
        FirestoreManager.setEnvironment(FirestoreEnvironment.DEVELOP)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { uiAutomator(checkScreen) }
        } finally {
            FirestoreManager.currentEnvironment = previousEnvironment
        }
    }
}
