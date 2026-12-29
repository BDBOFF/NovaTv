package com.nova.tv.data

import android.content.Context

/** Offre affichée dans l'ancien écran d'abonnement (plus utilisé). */
data class Offer(val id: String, val label: String, val price: String, val detail: String, val highlight: Boolean = false)

/**
 * SamothTV est réservée à un usage personnel : ni essai, ni clé, ni vérification en ligne.
 * L'appli est toujours active. Cette classe garde la même forme qu'avant pour les écrans
 * qui la consultent encore ; l'ancien système de licence reste dans l'historique Git.
 */
@Suppress("UNUSED_PARAMETER")
class LicenseManager(context: Context) {

    companion object {
        const val TRIAL_DAYS = 3
        const val BUY_URL = "https://github.com/BDBOFF/SamothTV"
        const val STORE_ID = 0
        val offers: List<Offer> = emptyList()
    }

    enum class State { TRIAL, ACTIVE, EXPIRED }

    val state: State = State.ACTIVE
    val trialDaysLeft: Int = TRIAL_DAYS
    val key: String? = null
    val plan: String? = "Usage personnel"
    val expiresAt: Long? = null
    val isOwner: Boolean = true

    fun refresh() {}

    suspend fun activate(input: String): String? = null

    suspend fun revalidateIfNeeded(force: Boolean = false) {}

    suspend fun deactivate(): String? = null
}
