package com.dsgame.dslivestudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class StudioPlayer(
    val id: String,
    val name: String,
    val photoUri: String?
)

data class StudioMatch(
    val id: String,
    val playerAId: String,
    val playerBId: String,
    val eventName: String,
    val state: String
)

/** Persistent local player and match library. Data stays on this device. */
class PlayerMatchLibrary(context: Context) {
    private val prefs = context.getSharedPreferences("ds_live_studio_library", Context.MODE_PRIVATE)

    fun players(): List<StudioPlayer> = try {
        val array = JSONArray(prefs.getString("players", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            StudioPlayer(
                item.optString("id"),
                item.optString("name"),
                item.optString("photo").takeIf { it.isNotBlank() }
            )
        }
    } catch (_: Exception) { emptyList() }

    fun savePlayer(name: String, photoUri: String?): StudioPlayer {
        val clean = name.trim().ifBlank { "PLAYER" }
        val all = players().toMutableList()
        val existing = all.indexOfFirst { it.name.equals(clean, ignoreCase = true) }
        val player = if (existing >= 0) {
            val old = all[existing]
            old.copy(photoUri = photoUri ?: old.photoUri).also { all[existing] = it }
        } else {
            StudioPlayer(UUID.randomUUID().toString(), clean, photoUri).also { all.add(it) }
        }
        savePlayers(all)
        return player
    }

    fun saveMatch(playerAId: String, playerBId: String, eventName: String): StudioMatch {
        val match = StudioMatch(
            UUID.randomUUID().toString(), playerAId, playerBId,
            eventName.trim().ifBlank { "DS GAME" }, "UPCOMING"
        )
        val all = matches().toMutableList()
        all.add(match)
        saveMatches(all)
        return match
    }

    fun matches(): List<StudioMatch> = try {
        val array = JSONArray(prefs.getString("matches", "[]") ?: "[]")
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            StudioMatch(
                item.optString("id"), item.optString("a"), item.optString("b"),
                item.optString("event"), item.optString("state", "UPCOMING")
            )
        }
    } catch (_: Exception) { emptyList() }

    fun setMatchState(id: String, state: String) {
        saveMatches(matches().map { if (it.id == id) it.copy(state = state) else it })
    }

    fun deleteMatch(id: String) {
        saveMatches(matches().filterNot { it.id == id })
    }

    fun deleteAllMatches() {
        saveMatches(emptyList())
    }

    private fun savePlayers(items: List<StudioPlayer>) {
        val array = JSONArray()
        items.forEach { p ->
            array.put(JSONObject().put("id", p.id).put("name", p.name).put("photo", p.photoUri ?: ""))
        }
        prefs.edit().putString("players", array.toString()).apply()
    }

    private fun saveMatches(items: List<StudioMatch>) {
        val array = JSONArray()
        items.forEach { m ->
            array.put(JSONObject().put("id", m.id).put("a", m.playerAId).put("b", m.playerBId)
                .put("event", m.eventName).put("state", m.state))
        }
        prefs.edit().putString("matches", array.toString()).apply()
    }
}
