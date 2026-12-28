package androidx.compose.ui.platform

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

val LocalContext = staticCompositionLocalOf<Context> { error("Contexte absent") }
val LocalConfiguration = compositionLocalOf<Configuration> { error("Configuration absente") }
