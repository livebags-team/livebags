package com.castlemints.livebags.seeker

import android.content.Context
import android.os.Build

/**
 * Seeker perks. A wallet that holds a Seeker Genesis Token (checked by our proxy against mainnet,
 * the same way Solana Mobile's own package does) is a verified Seeker owner and gets more live bags.
 */
object Seeker {
    const val FREE_PINNED = 3
    const val SEEKER_PINNED = 5

    private fun prefs(context: Context) = context.getSharedPreferences("seeker", Context.MODE_PRIVATE)

    fun save(context: Context, address: String, verified: Boolean, memberNumber: Int?) {
        prefs(context).edit()
            .putString("address", address)
            .putBoolean("verified", verified)
            .putInt("member", memberNumber ?: -1)
            .apply()
    }

    fun clear(context: Context) = prefs(context).edit().clear().apply()

    fun verified(context: Context): Boolean = prefs(context).getBoolean("verified", false)

    fun memberNumber(context: Context): Int? = prefs(context).getInt("member", -1).takeIf { it >= 0 }

    /** Live Updates you can pin at once: 3, or 5 for verified Seeker owners. */
    fun maxPinned(context: Context): Int = if (verified(context)) SEEKER_PINNED else FREE_PINNED

    /** Running on a Seeker phone (Solana Mobile's "platform constants" check). */
    val isSeekerDevice: Boolean
        get() = Build.MODEL.contains("Seeker", ignoreCase = true) ||
            Build.MANUFACTURER.contains("Solana Mobile", ignoreCase = true)
}
