package android.widget

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nova.tv.ui.Type
import kotlinx.coroutines.delay

/** Petit message en bas de l'écran, comme les « toasts » Android. */
class Toast private constructor(internal val text: String, internal val duration: Int) {
    fun show() {
        // Une appli iPhone ne se quitte pas avec « Retour » : ce message Android n'a pas de sens ici
        if (!text.startsWith("Appuyez à nouveau sur Retour")) current = this
    }

    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1
        internal var current by mutableStateOf<Toast?>(null)
        fun makeText(context: Context, text: CharSequence, duration: Int) = Toast(text.toString(), duration)
    }
}

@Composable
fun BoxScope.ToastHost() {
    val toast = Toast.current
    var last by remember { mutableStateOf("") }
    LaunchedEffect(toast) {
        if (toast != null) {
            last = toast.text
            delay(if (toast.duration == Toast.LENGTH_LONG) 3500 else 2000)
            if (Toast.current === toast) Toast.current = null
        }
    }
    AnimatedVisibility(
        toast != null, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 64.dp),
        enter = fadeIn(), exit = fadeOut(),
    ) {
        Box(
            Modifier.padding(horizontal = 24.dp).widthIn(max = 420.dp).clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF2E2E36)).padding(horizontal = 18.dp, vertical = 12.dp)
        ) { Text(toast?.text ?: last, style = Type.Body, color = Color.White, textAlign = TextAlign.Center) }
    }
}
