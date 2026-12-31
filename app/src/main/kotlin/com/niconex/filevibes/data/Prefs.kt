package com.niconex.filevibes.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.ops.Sort
import com.niconex.filevibes.ops.SortBy
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

enum class Theme { System, Light, Dark }

/** Settings, as Compose state that writes itself down. */
class Prefs(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private inner class Saved<T>(private val key: String, read: (String?) -> T, private val write: (T) -> String) : ReadWriteProperty<Any?, T> {
        private var value by mutableStateOf(read(store.getString(key, null)))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            this.value = value
            store.edit { putString(key, write(value)) }
        }
    }

    private fun flag(key: String, default: Boolean) = Saved(key, { it?.toBoolean() ?: default }, Boolean::toString)
    private inline fun <reified E : Enum<E>> choice(key: String, default: E) =
        Saved(key, { s -> enumValues<E>().firstOrNull { it.name == s } ?: default }, { it.name })

    var theme by choice("theme", Theme.System)
    var wallpaperColors by flag("wallpaperColors", true)
    var showHidden by flag("showHidden", false)
    var grid by flag("grid", false)
    var twoPanes by flag("twoPanes", false)
    var useTrash by flag("useTrash", true)
    var wrapLines by flag("wrapLines", false)
    var textSize by Saved("textSize", { it?.toFloatOrNull() ?: 14f }, Float::toString)
    private var sortBy by choice("sortBy", SortBy.Name)
    private var descending by flag("descending", false)
    var sort: Sort
        get() = Sort(sortBy, descending)
        set(value) {
            sortBy = value.by
            descending = value.descending
        }

    /** Of pictures, music and the other kinds, which come from all over. */
    var collectionSort: Sort
        get() = Sort(collectionSortBy, collectionDescending)
        set(value) {
            collectionSortBy = value.by
            collectionDescending = value.descending
        }
    private var collectionSortBy by choice("collectionSortBy", SortBy.Date)
    private var collectionDescending by flag("collectionDescending", true)

    /** Folders pinned to the home screen. No name or path holds a control character or a line break worth keeping. */
    var favorites: List<Loc> by Saved(
        "favorites",
        { s -> s.orEmpty().split('\n').filter { '\t' in it }.map { Loc(it.substringBefore('\t'), it.substringAfter('\t')) } },
        { list -> list.joinToString("\n") { "${it.mount}\t${it.path}" } },
    )
}
