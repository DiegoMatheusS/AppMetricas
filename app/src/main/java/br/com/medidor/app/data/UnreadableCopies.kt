package br.com.medidor.app.data

import android.content.Context

/**
 * Saved text that this version of the app could not fully read. It is kept, exactly as it
 * was, before new data takes its place, so that a damaged document is never simply lost.
 */
internal class UnreadableCopies(context: Context) {
    private val store = LocalDocuments(context, "unreadable_copies_v1")

    /** Call inside the transaction that replaces [raw]. */
    fun keep(kind: String, raw: String) = store.transaction {
        val saved = store.all
        if (saved.any { (key, value) -> key.startsWith("$kind-") && value == raw }) return@transaction
        val newest = saved.keys.mapNotNull { it.substringAfterLast('-').toLongOrNull() }.maxOrNull() ?: 0
        val editor = store.edit().putString("$kind-${maxOf(System.currentTimeMillis(), newest + 1)}", raw)
        saved.keys.filter { it.startsWith("$kind-") }.sortedByDescending { it.substringAfterLast('-').toLongOrNull() ?: 0 }
            .drop(MAX_COPIES - 1).forEach { editor.remove(it) }
        check(editor.commit()) { "Não foi possível guardar a cópia dos dados anteriores." }
    }

    /** Oldest first. */
    fun list(kind: String): List<String> = store.all.filterKeys { it.startsWith("$kind-") }
        .toList().sortedBy { it.first.substringAfterLast('-').toLongOrNull() ?: 0 }.map { it.second }

    fun clear(kind: String) = store.transaction {
        val editor = store.edit()
        store.all.keys.filter { it.startsWith("$kind-") }.forEach { editor.remove(it) }
        check(editor.commit()) { "Não foi possível apagar a cópia dos dados anteriores." }
    }

    companion object {
        const val PROJECT = "project"
        const val HISTORY = "history"
        const val MAX_COPIES = 5
    }
}
