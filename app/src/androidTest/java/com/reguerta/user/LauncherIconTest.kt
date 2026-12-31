package com.reguerta.user

import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconTest {
    @Test
    fun bothLauncherIconsProvideAdaptiveLayersAndSupportTheming() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (resource in listOf(R.mipmap.ic_launcher, R.mipmap.ic_launcher_round)) {
            val name = context.resources.getResourceName(resource)
            val icon = context.getDrawable(resource)
            assertTrue(name, icon is AdaptiveIconDrawable)
            icon as AdaptiveIconDrawable
            assertNotNull(name, icon.background)
            assertNotNull(name, icon.foreground)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                assertNotNull(name, icon.monochrome)
            }
        }
    }
}
