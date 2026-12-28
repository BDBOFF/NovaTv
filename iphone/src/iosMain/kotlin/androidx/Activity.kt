package androidx.activity.compose

import androidx.compose.runtime.Composable

/** Retour Android = balayage depuis le bord gauche sur iPhone. */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) =
    androidx.compose.ui.backhandler.BackHandler(enabled, onBack)
