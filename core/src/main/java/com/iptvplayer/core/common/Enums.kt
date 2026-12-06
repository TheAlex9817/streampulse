package com.iptvplayer.core.common

/**
 * Parses an enum from its [Enum.name], falling back to [default].
 *
 * Values come from storage shared across builds (DataStore, Room columns,
 * backup files), so an unknown or missing name must degrade to a default
 * instead of crashing the reader.
 */
inline fun <reified T : Enum<T>> enumOrDefault(value: String?, default: T): T =
    value?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default
