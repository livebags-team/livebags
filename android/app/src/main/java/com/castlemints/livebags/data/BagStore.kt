package com.castlemints.livebags.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Bags live in one small JSON file; the UI and the tracker service share this instance. */
class BagStore(context: Context) {
    private val file = File(context.filesDir, "bags.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val serializer = ListSerializer(Bag.serializer())
    private val lock = Any()
    private val _bags = MutableStateFlow(load())
    val bags: StateFlow<List<Bag>> = _bags.asStateFlow()

    private fun load(): List<Bag> = runCatching {
        if (file.exists()) json.decodeFromString(serializer, file.readText()) else emptyList()
    }.getOrElse { emptyList() }

    private fun save(list: List<Bag>) {
        val tmp = File(file.parentFile, "bags.json.tmp")
        tmp.writeText(json.encodeToString(serializer, list))
        tmp.renameTo(file)
    }

    fun get(id: String): Bag? = _bags.value.firstOrNull { it.id == id }

    fun pinnedOpen(): List<Bag> = _bags.value.filter { it.isOpen && it.pinned }

    fun add(bag: Bag) = mutate { it + bag }

    fun update(id: String, change: (Bag) -> Bag) = mutate { list -> list.map { if (it.id == id) change(it) else it } }

    fun remove(id: String) = mutate { list -> list.filterNot { it.id == id } }

    private fun mutate(change: (List<Bag>) -> List<Bag>) {
        synchronized(lock) {
            val next = change(_bags.value)
            save(next)
            _bags.value = next
        }
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        /** Live Updates are capped so the shade stays readable. */
        const val MAX_PINNED = 3
    }
}
