package com.example

import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import com.example.ui.MetaVaultApp
import com.example.ui.viewmodel.MetaVaultViewModel

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: MetaVaultViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )

        val app = application as MetaVaultApplication
        viewModel = ViewModelProvider(
            this,
            MetaVaultViewModel.Factory(applicationContext, app.container)
        )[MetaVaultViewModel::class.java]

        val animatorScale = runCatching {
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        val systemReducedMotion = animatorScale == 0f

        setContent {
            MetaVaultApp(
                viewModel = viewModel,
                systemReducedMotion = systemReducedMotion
            )
        }
    }
}
