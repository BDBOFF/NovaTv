package androidx.compose.ui.viewinterop

import android.content.Context
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import platform.UIKit.UIApplication

@Composable
fun <T : View> AndroidView(factory: (Context) -> T, modifier: Modifier = Modifier, update: (T) -> Unit = {}) {
    val context = LocalContext.current
    val view = remember { factory(context) }
    DisposableEffect(view) {
        if (view.keepScreenOn) UIApplication.sharedApplication.idleTimerDisabled = true
        onDispose { if (view.keepScreenOn) UIApplication.sharedApplication.idleTimerDisabled = false }
    }
    UIKitView(
        factory = { view.nativeView },
        modifier = modifier,
        update = { update(view) },
        // Les gestes (volume, luminosité, zapping) restent gérés par l'interface Compose
        properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false),
    )
}
