package dev.zohaib.billingkit

import android.content.Context

/** Keeps granted purchase tokens in SharedPreferences so grants never repeat after a restart. */
internal class PrefsGrantStore(context: Context) : GrantStore {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val tokens = LinkedHashSet(prefs.getString(KEY, "").orEmpty().lines().filter { it.isNotEmpty() })

    override fun isGranted(token: String) = token in tokens

    override fun markGranted(token: String) {
        if (!tokens.add(token)) return
        while (tokens.size > MAX) tokens.remove(tokens.first())
        prefs.edit().putString(KEY, tokens.joinToString("\n")).commit()
    }

    private companion object {
        const val FILE = "dev.zohaib.billingkit.grants"
        const val KEY = "tokens"
        const val MAX = 1000
    }
}
