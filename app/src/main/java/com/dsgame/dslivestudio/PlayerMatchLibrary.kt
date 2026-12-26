package com.dsgame.dslivestudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class StudioPlayer(val id: String, val name: String, val photoUri: String?)

data class StudioMatch(
    val id: String,
    val playerAId: String,
    val playerBId: String,
    val eventName: String,
    val state: String,
    val scoreA: Int = 0,
    val scoreB: Int = 0,
    val winnerId: String? = null
)

/** Local persistent tournament data. Match IDs and player IDs are stable across UI/overlay refreshes. */
class PlayerMatchLibrary(context: Context) {
    private val prefs = context.getSharedPreferences("ds_live_studio_library", Context.MODE_PRIVATE)

    fun players(): List<StudioPlayer> = try {
        val a = JSONArray(prefs.getString("players", "[]") ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            StudioPlayer(o.optString("id"), o.optString("name"), o.optString("photo").takeIf { it.isNotBlank() })
        }
    } catch (_: Exception) { emptyList() }

    /** General player-library save: reuse an existing profile with the same name. */
    fun savePlayer(name: String, photoUri: String?): StudioPlayer {
        val clean = name.trim().ifBlank { "PLAYER" }
        val all = players().toMutableList()
        val index = all.indexOfFirst { it.name.equals(clean, true) }
        val player = if (index >= 0) {
            all[index].copy(photoUri = photoUri ?: all[index].photoUri).also { all[index] = it }
        } else StudioPlayer(UUID.randomUUID().toString(), clean, photoUri).also { all.add(it) }
        savePlayers(all)
        return player
    }

    /** Tournament entries get unique IDs even when two participants share the same display name. */
    fun saveTournamentPlayer(name: String, photoUri: String?): StudioPlayer {
        val player = StudioPlayer(UUID.randomUUID().toString(), name.trim().ifBlank { "PLAYER" }, photoUri)
        savePlayers(players() + player)
        return player
    }

    fun saveMatch(playerAId: String, playerBId: String, eventName: String): StudioMatch {
        val match = StudioMatch(UUID.randomUUID().toString(), playerAId, playerBId,
            eventName.trim().ifBlank { "DS GAME" }, "UPCOMING")
        saveMatches(matches() + match)
        return match
    }

    fun matches(): List<StudioMatch> = try {
        val a = JSONArray(prefs.getString("matches", "[]") ?: "[]")
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            StudioMatch(o.optString("id"), o.optString("a"), o.optString("b"), o.optString("event"),
                o.optString("state", "UPCOMING"), o.optInt("scoreA"), o.optInt("scoreB"),
                o.optString("winner").takeIf { it.isNotBlank() })
        }
    } catch (_: Exception) { emptyList() }

    /**
     * Creates a shuffled single-elimination bracket. Only the first round is stored initially;
     * later rounds are generated from actual winners, preventing duplicate/manual match trees.
     * BYEs are completed automatically and advance without requiring a score.
     */
    fun createSingleEliminationBracket(participantIds: List<String>, shuffle: Boolean = true): List<StudioMatch> {
        val knownPlayerIds = players().map { it.id }.toSet()
        // A participant can only occupy one bracket slot; remove duplicate IDs
        // before validating so a player cannot be paired against themselves.
        val valid = participantIds.distinct().filter { id -> id in knownPlayerIds }
        require(valid.size >= 2) { "Minimal dua peserta unik diperlukan." }
        require(valid.size <= 128) { "Maksimal 128 peserta untuk satu turnamen." }
        // Randomize the draw and avoid repeating the exact same first-round pairings
        // from the previous tournament whenever another valid draw exists.
        fun drawKey(order: List<String>): String {
            val size = Integer.highestOneBit(order.size - 1).let { it shl 1 }
            val byes = size - order.size
            val pairs = mutableListOf<String>()
            var index = 0
            for (slot in 0 until size / 2) {
                val a = order[index++]
                val b = if (slot < byes) "" else order[index++]
                if (b.isNotBlank()) pairs.add(listOf(a, b).sorted().joinToString("~"))
            }
            return pairs.sorted().joinToString("|")
        }
        val previousDraw = prefs.getString("last_first_round_draw", null)
        var ordered = if (shuffle) valid.shuffled() else valid
        if (shuffle && valid.size > 2 && previousDraw != null && drawKey(ordered) == previousDraw) {
            var attempts = 0
            while (attempts++ < 100 && drawKey(ordered) == previousDraw) {
                ordered = valid.shuffled()
            }
            if (drawKey(ordered) == previousDraw) {
                ordered = valid.drop(1) + valid.first()
            }
        }
        prefs.edit().putString("last_first_round_draw", drawKey(ordered)).apply()
        val firstRoundSize = Integer.highestOneBit(ordered.size - 1).let { it shl 1 }
        val matchCount = firstRoundSize / 2
        val byeCount = firstRoundSize - ordered.size
        val round = mutableListOf<StudioMatch>()
        var playerIndex = 0
        // Spread BYEs as single-player matches first; never create empty-vs-empty slots.
        for (i in 0 until matchCount) {
            val hasBye = i < byeCount
            val a = ordered[playerIndex++]
            val b = if (hasBye) "" else ordered[playerIndex++]
            round.add(StudioMatch(UUID.randomUUID().toString(), a, b,
                "BABAK 1 • MATCH ${i + 1}", if (hasBye) "COMPLETED" else "UPCOMING",
                winnerId = if (hasBye) a else null))
        }
        saveMatches(round)
        prefs.edit().putString("tournament_format", "SINGLE_ELIMINATION").remove("champion_id").apply()
        advanceCompletedRounds()
        return matches()
    }

    /**
     * Returns the active unfinished match first so a SELECTED match can be resumed.
     * Otherwise returns the earliest scheduled match by round and match number.
     */
    fun nextUpcomingMatch(): StudioMatch? {
        val all = matches()
        fun order(match: StudioMatch): Pair<Int, Int> {
            val round = Regex("BABAK\\s+(\\d+)", RegexOption.IGNORE_CASE)
                .find(match.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
            val number = Regex("MATCH\\s+(\\d+)", RegexOption.IGNORE_CASE)
                .find(match.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
            return round to number
        }
        return all.filter { it.state == "SELECTED" }.minWithOrNull(compareBy<StudioMatch> { order(it).first }.thenBy { order(it).second })
            ?: all.filter { it.state == "UPCOMING" }.minWithOrNull(compareBy<StudioMatch> { order(it).first }.thenBy { order(it).second })
    }

    fun setMatchState(id: String, state: String) {
        // Keep exactly one active selection. Releasing the previous selection
        // prevents Next Match from reopening an older match.
        saveMatches(matches().map { match ->
            when {
                match.id == id && match.state != "COMPLETED" -> match.copy(state = state)
                state == "SELECTED" && match.state == "SELECTED" && match.id != id ->
                    match.copy(state = "UPCOMING")
                else -> match
            }
        })
    }

    fun updateScore(id: String, scoreA: Int, scoreB: Int) {
        saveMatches(matches().map {
            if (it.id == id && it.state != "COMPLETED")
                it.copy(scoreA = scoreA.coerceIn(0, 99), scoreB = scoreB.coerceIn(0, 99))
            else it
        })
    }

    fun finishMatchAndAdvance(id: String, scoreA: Int, scoreB: Int): String? {
        if (scoreA == scoreB) return null
        val current = matches().firstOrNull { it.id == id } ?: return null
        if (current.state == "COMPLETED") return current.winnerId
        val winner = if (scoreA > scoreB) current.playerAId else current.playerBId
        if (winner.isBlank()) return null
        saveMatches(matches().map {
            if (it.id == id) it.copy(state = "COMPLETED", scoreA = scoreA.coerceIn(0,99),
                scoreB = scoreB.coerceIn(0,99), winnerId = winner) else it
        })
        when (tournamentFormat()) {
            "DOUBLE_ELIMINATION" -> advanceDoubleElimination()
            "ROUND_ROBIN" -> updateRoundRobinChampion()
            else -> advanceCompletedRounds()
        }
        return winner
    }

    /**
     * Standard double-elimination routing:
     * LB odd rounds consolidate LB survivors; LB even rounds pair survivors
     * with the losers dropping from the matching WB round. Every entrant is
     * eliminated only after their second loss. SE progression remains untouched.
     */
    private fun advanceDoubleElimination() {
        fun roundOf(m: StudioMatch): Int =
            Regex("BABAK\\s+(\\d+)", RegexOption.IGNORE_CASE)
                .find(m.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        fun matchesAt(all: List<StudioMatch>, prefix: String, round: Int) =
            all.filter { it.eventName.startsWith(prefix, true) && roundOf(it) == round }
                .sortedBy { Regex("MATCH\\s+(\\d+)", RegexOption.IGNORE_CASE)
                    .find(it.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE }

        fun winners(ms: List<StudioMatch>) = ms.mapNotNull { it.winnerId?.takeIf(String::isNotBlank) }
        fun losers(ms: List<StudioMatch>) = ms.mapNotNull { m ->
            when (m.winnerId) {
                m.playerAId -> m.playerBId.takeIf(String::isNotBlank)
                m.playerBId -> m.playerAId.takeIf(String::isNotBlank)
                else -> null
            }
        }
        fun createRound(ids: List<String>, prefix: String, round: Int): List<StudioMatch> {
            require(ids.distinct().size == ids.size) { "Pemain ganda terdeteksi dalam round $prefix $round." }
            val out = mutableListOf<StudioMatch>()
            for (i in ids.indices step 2) {
                val a = ids[i]
                val b = ids.getOrNull(i + 1) ?: ""
                require(b.isBlank() || a != b) { "Tidak boleh membuat pertandingan melawan diri sendiri." }
                val bye = b.isBlank()
                out += StudioMatch(UUID.randomUUID().toString(), a, b,
                    "$prefix • BABAK $round • MATCH ${i / 2 + 1}",
                    if (bye) "COMPLETED" else "UPCOMING", winnerId = if (bye) a else null)
            }
            return out
        }

        // Resolve completed WB rounds one at a time; BYEs count as wins, not losses.
        var safety = 0
        while (safety++ < 30) {
            val all = matches()
            val wb = all.filter { it.eventName.startsWith("WINNERS BRACKET", true) }
            if (wb.isEmpty()) return
            val wbRound = wb.maxOfOrNull(::roundOf) ?: return
            val wbCurrent = matchesAt(all, "WINNERS BRACKET", wbRound)
            if (wbCurrent.any { it.state != "COMPLETED" }) return
            val wbWinners = winners(wbCurrent)
            val wbLosers = losers(wbCurrent)

            if (wbWinners.size > 1 && all.none {
                    it.eventName.startsWith("WINNERS BRACKET", true) && roundOf(it) == wbRound + 1
                }) {
                saveMatches(matches() + createRound(wbWinners, "WINNERS BRACKET", wbRound + 1))
            }

            val lb = all.filter { it.eventName.startsWith("LOSERS BRACKET", true) }
            val lbRound = lb.maxOfOrNull(::roundOf) ?: 0
            val lbCurrent = if (lbRound == 0) emptyList() else matchesAt(all, "LOSERS BRACKET", lbRound)
            if (lbCurrent.any { it.state != "COMPLETED" }) return
            val lbWinners = winners(lbCurrent)

            val nextLbRound = lbRound + 1
            // A double-elimination bracket with W winners rounds has exactly
            // 2W-2 losers rounds. Do not manufacture a phantom one-player BYE
            // round after the final LB match; proceed directly to Grand Final.
            val maxLbRound = (2 * wbRound - 2).coerceAtLeast(1)
            val dropRound = if (nextLbRound == 1) 1 else nextLbRound / 2 + 1
            val dropMatches = matchesAt(all, "WINNERS BRACKET", dropRound)
            val dropReady = dropRound <= wbRound && dropMatches.isNotEmpty() &&
                dropMatches.all { it.state == "COMPLETED" }

            // Round 1 receives WB round 1 losers; even LB rounds receive new WB drops.
            // Odd LB rounds after round 1 only consolidate current LB winners.
            val entrants = when {
                nextLbRound > maxLbRound -> emptyList()
                nextLbRound == 1 -> if (dropReady) wbLosers else emptyList()
                nextLbRound % 2 == 0 -> if (dropReady) lbWinners + losers(dropMatches) else emptyList()
                else -> lbWinners
            }
            if (entrants.isNotEmpty() && lb.none { roundOf(it) == nextLbRound }) {
                saveMatches(matches() + createRound(entrants, "LOSERS BRACKET", nextLbRound))
                continue
            }

            // The LB champion can be determined only after all routed LB rounds are complete.
            val wbChampion = wbWinners.singleOrNull() ?: return
            val lbAll = matches().filter { it.eventName.startsWith("LOSERS BRACKET", true) }
            val finalLbRound = lbAll.maxOfOrNull(::roundOf) ?: 0
            if (finalLbRound == 0) return
            val finalLb = matchesAt(matches(), "LOSERS BRACKET", finalLbRound)
            if (finalLb.any { it.state != "COMPLETED" }) return
            val lbChampion = winners(finalLb).singleOrNull() ?: return
            if (lbChampion == wbChampion) return

            val currentMatches = matches()
            val gf = currentMatches.firstOrNull { it.eventName.startsWith("GRAND FINAL", true) }
            if (gf == null) {
                saveMatches(currentMatches + StudioMatch(UUID.randomUUID().toString(), wbChampion, lbChampion,
                    "GRAND FINAL • MATCH 1", "UPCOMING"))
                return
            }
            if (gf.state != "COMPLETED") return
            if (gf.winnerId == wbChampion) {
                prefs.edit().putString("champion_id", wbChampion).apply()
                return
            }
            val reset = currentMatches.firstOrNull { it.eventName.startsWith("RESET FINAL", true) }
            if (reset == null) {
                saveMatches(currentMatches + StudioMatch(UUID.randomUUID().toString(), wbChampion, lbChampion,
                    "RESET FINAL • MATCH 1", "UPCOMING"))
                return
            }
            if (reset.state == "COMPLETED") prefs.edit().putString("champion_id", reset.winnerId).apply()
            return
        }
    }

    private fun updateRoundRobinChampion() {
        val all = matches()
        val standings = roundRobinStandings()
        if (all.isNotEmpty() && all.all { it.state == "COMPLETED" } && standings.isNotEmpty())
            prefs.edit().putString("champion_id", standings.first().playerId).apply()
    }

    /** Builds exactly one next round after every match in the current round is complete. */
    private fun advanceCompletedRounds() {
        // New formats have their own match routing; never let the legacy SE
        // generator append BABAK rounds into Round Robin or Double Elimination.
        if (tournamentFormat() != "SINGLE_ELIMINATION") return
        var safety = 0
        while (safety++ < 10) {
            val all = matches()
            val roundNumbers = all.mapNotNull {
                Regex("BABAK\\s+(\\d+)", RegexOption.IGNORE_CASE).find(it.eventName)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull()
            }
            val currentRound = roundNumbers.maxOrNull() ?: return
            val prefix = "BABAK $currentRound"
            val current = all.filter { it.eventName.startsWith(prefix, true) }
            if (current.isEmpty() || current.any { it.state != "COMPLETED" }) return
            val winners = current.sortedBy {
                Regex("MATCH\\s+(\\d+)", RegexOption.IGNORE_CASE).find(it.eventName)
                    ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
            }.mapNotNull { it.winnerId?.takeIf(String::isNotBlank) }
            if (winners.size == 1) {
                prefs.edit().putString("champion_id", winners.first()).apply()
                return
            }
            if (winners.size < 2) return
            val nextPrefix = "BABAK ${currentRound + 1}"
            if (all.any { it.eventName.startsWith(nextPrefix, true) }) return
            val next = mutableListOf<StudioMatch>()
            for (i in winners.indices step 2) {
                val a = winners[i]
                val b = winners.getOrNull(i + 1) ?: ""
                val bye = b.isBlank()
                next.add(StudioMatch(UUID.randomUUID().toString(), a, b,
                    "$nextPrefix • MATCH ${i / 2 + 1}", if (bye) "COMPLETED" else "UPCOMING",
                    winnerId = if (bye) a else null))
            }
            if (current.size == 2 && winners.size == 2 && all.none { it.eventName.startsWith("JUARA 3", true) }) {
                val losers = current.sortedBy {
                    Regex("MATCH\\s+(\\d+)", RegexOption.IGNORE_CASE).find(it.eventName)
                        ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
                }.mapNotNull { m ->
                    if (m.winnerId == m.playerAId) m.playerBId.takeIf { it.isNotBlank() }
                    else if (m.winnerId == m.playerBId) m.playerAId.takeIf { it.isNotBlank() } else null
                }
                if (losers.size == 2) {
                    next.add(StudioMatch(UUID.randomUUID().toString(), losers[0], losers[1], "JUARA 3 • MATCH 1", "UPCOMING"))
                } else if (losers.size == 1) {
                    // In a three-player bracket, the sole non-final loser is
                    // automatically third; there is no second player for a bronze match.
                    next.add(StudioMatch(UUID.randomUUID().toString(), losers[0], "", "JUARA 3 • OTOMATIS", "COMPLETED", winnerId = losers[0]))
                }
            }
            saveMatches(all + next)
            // Loop again so rounds consisting entirely of BYEs auto-resolve.
        }
    }

    fun championId(): String? = prefs.getString("champion_id", null)

    /** Podium is shown only after the actual one-match final is completed. */
    fun podiumIds(): Triple<String?, String?, String?> {
        val all = matches()
        val champion = championId()?.takeIf(String::isNotBlank)
        val rounds = all.filter { it.eventName.startsWith("BABAK ", true) }
            .groupBy { Regex("BABAK\\s+(\\d+)", RegexOption.IGNORE_CASE)
                .find(it.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0 }
        val finalMatch = if (champion == null) null else rounds.values
            .filter { round -> round.size == 1 }
            .flatten()
            .firstOrNull { it.state == "COMPLETED" && it.winnerId == champion &&
                it.playerAId.isNotBlank() && it.playerBId.isNotBlank() }
        val thirdMatch = all.firstOrNull { it.eventName.startsWith("JUARA 3", true) && it.state == "COMPLETED" }
        fun loser(m: StudioMatch?): String? = m?.let {
            if (it.winnerId == it.playerAId) it.playerBId.takeIf(String::isNotBlank)
            else if (it.winnerId == it.playerBId) it.playerAId.takeIf(String::isNotBlank) else null
        }
        return Triple(finalMatch?.winnerId, loser(finalMatch), thirdMatch?.winnerId)
    }


    /** Creates a complete Round Robin schedule as a separate tournament format. */
    fun createRoundRobinBracket(participantIds: List<String>, shuffle: Boolean = false): List<StudioMatch> {
        val known = players().map { it.id }.toSet()
        val valid = participantIds.distinct().filter { it in known }
        require(valid.size in 2..64) { "Round Robin membutuhkan 2–64 peserta unik." }
        val fixtures = TournamentModeEngine.roundRobinFixtures(valid, shuffle)
        val matches = fixtures.map { f ->
            StudioMatch(UUID.randomUUID().toString(), f.playerAId, f.playerBId,
                "ROUND ROBIN • BABAK ${f.round} • MATCH ${f.matchNumber}", "UPCOMING")
        }
        saveMatches(matches)
        prefs.edit().putString("tournament_format", "ROUND_ROBIN").remove("champion_id").apply()
        return matches
    }

    /** Creates the opening Winners Bracket round for a separate Double Elimination session. */
    fun createDoubleEliminationBracket(participantIds: List<String>, shuffle: Boolean = true): List<StudioMatch> {
        val known = players().map { it.id }.toSet()
        val valid = participantIds.distinct().filter { it in known }
        require(valid.size in 2..64) { "Double Elimination membutuhkan 2–64 peserta unik." }
        val fixtures = TournamentModeEngine.doubleEliminationOpeningRound(valid, shuffle)
        val matches = fixtures.map { f ->
            StudioMatch(UUID.randomUUID().toString(), f.playerAId,
                if (f.playerBId == "BYE") "" else f.playerBId,
                "WINNERS BRACKET • BABAK ${f.round} • MATCH ${f.matchNumber}",
                f.status, winnerId = f.winnerId)
        }
        saveMatches(matches)
        prefs.edit().putString("tournament_format", "DOUBLE_ELIMINATION").remove("champion_id").apply()
        return matches
    }

    /** Round Robin table is calculated from finished match scores, never manual operator guesses. */
    fun roundRobinStandings(): List<TournamentModeEngine.Standing> {
        val format = prefs.getString("tournament_format", "SINGLE_ELIMINATION")
        if (format != "ROUND_ROBIN") return emptyList()
        val activeIds = matches().flatMap { listOf(it.playerAId, it.playerBId) }.filter { it.isNotBlank() }.distinct()
        val fixtures = matches().map { m ->
            TournamentModeEngine.Fixture(m.id, "ROUND ROBIN", 0, 0, m.playerAId, m.playerBId,
                m.state, m.scoreA, m.scoreB, m.winnerId)
        }
        return TournamentModeEngine.roundRobinStandings(activeIds, fixtures)
    }

    fun tournamentFormat(): String = prefs.getString("tournament_format", "SINGLE_ELIMINATION") ?: "SINGLE_ELIMINATION"

    /**
     * Archives the current tournament snapshot before clearing the active bracket.
     * Player profiles remain available; only the active match session is reset.
     */
    fun archiveCurrentTournament(): Boolean {
        val currentMatches = matches()
        if (currentMatches.isEmpty()) {
            prefs.edit().putString("matches", "[]").remove("champion_id").apply()
            return false
        }
        val podium = podiumIds()
        val playerMap = players().associateBy { it.id }
        val referencedIds = currentMatches.flatMap { listOf(it.playerAId, it.playerBId, it.winnerId ?: "") }
            .filter { it.isNotBlank() }.toSet() + listOfNotNull(podium.first, podium.second, podium.third)
        val playerSnapshot = JSONArray()
        referencedIds.forEach { id ->
            val player = playerMap[id] ?: return@forEach
            playerSnapshot.put(JSONObject().put("id", player.id).put("name", player.name)
                .put("photo", player.photoUri ?: ""))
        }
        val matchSnapshot = JSONArray()
        currentMatches.forEach { m ->
            matchSnapshot.put(JSONObject().put("id", m.id).put("a", m.playerAId).put("b", m.playerBId)
                .put("event", m.eventName).put("state", m.state).put("scoreA", m.scoreA)
                .put("scoreB", m.scoreB).put("winner", m.winnerId ?: ""))
        }
        val archive = JSONObject()
            .put("archivedAt", System.currentTimeMillis())
            .put("champion", podium.first ?: "")
            .put("second", podium.second ?: "")
            .put("third", podium.third ?: "")
            .put("players", playerSnapshot)
            .put("matches", matchSnapshot)
        val history = try { JSONArray(prefs.getString("tournament_history", "[]") ?: "[]") }
            catch (_: Exception) { JSONArray() }
        history.put(archive)
        val bounded = JSONArray()
        for (i in (history.length() - 30).coerceAtLeast(0) until history.length()) {
            bounded.put(history.getJSONObject(i))
        }
        prefs.edit().putString("tournament_history", bounded.toString())
            .putString("matches", "[]").remove("champion_id").apply()
        return true
    }

    fun tournamentHistoryLabels(): List<String> {
        val history = try { JSONArray(prefs.getString("tournament_history", "[]") ?: "[]") }
            catch (_: Exception) { JSONArray() }
        return (history.length() - 1 downTo 0).mapNotNull { i ->
            val item = history.optJSONObject(i) ?: return@mapNotNull null
            val players = item.optJSONArray("players") ?: JSONArray()
            val names = (0 until players.length()).mapNotNull { index ->
                players.optJSONObject(index)?.optString("name")?.takeIf { it.isNotBlank() }
            }
            val championId = item.optString("champion")
            val championName = (0 until players.length()).mapNotNull { index ->
                players.optJSONObject(index)?.takeIf { it.optString("id") == championId }?.optString("name")
            }.firstOrNull().orEmpty().ifBlank { "Belum ada juara" }
            val date = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date(item.optLong("archivedAt")))
            "$date • ${names.size} peserta • Juara 1: $championName"
        }
    }

    fun tournamentHistoryDetails(displayIndex: Int): String? {
        val history = try { JSONArray(prefs.getString("tournament_history", "[]") ?: "[]") }
            catch (_: Exception) { JSONArray() }
        val index = history.length() - 1 - displayIndex
        val item = history.optJSONObject(index) ?: return null
        val playersArray = item.optJSONArray("players") ?: JSONArray()
        val names = mutableMapOf<String, String>()
        for (i in 0 until playersArray.length()) {
            val player = playersArray.optJSONObject(i) ?: continue
            names[player.optString("id")] = player.optString("name", "Pemain")
        }
        fun playerName(id: String): String = names[id].orEmpty().ifBlank { "—" }
        val date = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(item.optLong("archivedAt")))
        val podium = listOf("champion" to "JUARA 1", "second" to "JUARA 2", "third" to "JUARA 3")
            .joinToString("\n") { (key, label) -> "$label: ${playerName(item.optString(key))}" }
        val matches = item.optJSONArray("matches") ?: JSONArray()
        val results = (0 until matches.length()).mapNotNull { i ->
            val match = matches.optJSONObject(i) ?: return@mapNotNull null
            val a = playerName(match.optString("a"))
            val b = if (match.optString("b").isBlank()) "BYE" else playerName(match.optString("b"))
            val winner = playerName(match.optString("winner"))
            "${match.optString("event")} • $a vs $b • ${match.optInt("scoreA")}-${match.optInt("scoreB")} • ${match.optString("state")} ${if (winner != "—") "• Pemenang: $winner" else ""}"
        }
        return "Tanggal: $date\n\n$podium\n\nHASIL PERTANDINGAN\n" +
            if (results.isEmpty()) "Belum ada rincian pertandingan." else results.joinToString("\n")
    }

    fun deleteMatch(id: String) { saveMatches(matches().filterNot { it.id == id }) }
    fun deleteAllMatches() { saveMatches(emptyList()); prefs.edit().remove("champion_id").apply() }

    private fun savePlayers(items: List<StudioPlayer>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("photo", it.photoUri ?: "")) }
        prefs.edit().putString("players", a.toString()).apply()
    }

    private fun saveMatches(items: List<StudioMatch>) {
        val a = JSONArray()
        items.forEach { m ->
            a.put(JSONObject().put("id", m.id).put("a", m.playerAId).put("b", m.playerBId)
                .put("event", m.eventName).put("state", m.state).put("scoreA", m.scoreA)
                .put("scoreB", m.scoreB).put("winner", m.winnerId ?: ""))
        }
        prefs.edit().putString("matches", a.toString()).apply()
    }
}
