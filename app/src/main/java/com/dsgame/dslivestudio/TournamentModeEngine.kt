package com.dsgame.dslivestudio

/**
 * Isolated tournament-format helpers for DS LIVE STUDIO.
 *
 * Deliberately does not touch PlayerMatchLibrary's existing Single Elimination
 * methods or saved match format. Operator integration can consume these fixtures
 * and standings while keeping the original SE workflow unchanged.
 */
object TournamentModeEngine {
    enum class Format { SINGLE_ELIMINATION, DOUBLE_ELIMINATION, ROUND_ROBIN }

    data class Fixture(
        val id: String,
        val stage: String,
        val round: Int,
        val matchNumber: Int,
        val playerAId: String,
        val playerBId: String,
        val status: String = "UPCOMING",
        val scoreA: Int = 0,
        val scoreB: Int = 0,
        val winnerId: String? = null
    )

    data class Standing(
        val playerId: String,
        val played: Int,
        val wins: Int,
        val losses: Int,
        val pointsFor: Int,
        val pointsAgainst: Int,
        val points: Int
    )

    /** Round-robin fixtures use a circle schedule, ensuring every pair appears once. */
    fun roundRobinFixtures(participantIds: List<String>, shuffle: Boolean = false): List<Fixture> {
        val players = participantIds.distinct().let { if (shuffle) it.shuffled() else it }
        require(players.size in 2..64) { "Round Robin membutuhkan 2–64 peserta unik." }
        val slots = players.toMutableList()
        if (slots.size % 2 != 0) slots.add("BYE")
        val rounds = slots.size - 1
        val perRound = slots.size / 2
        val result = mutableListOf<Fixture>()
        repeat(rounds) { roundIndex ->
            repeat(perRound) { pairIndex ->
                val a = slots[pairIndex]
                val b = slots[slots.size - 1 - pairIndex]
                if (a != "BYE" && b != "BYE") {
                    result += Fixture(
                        id = "RR-R${roundIndex + 1}-M${pairIndex + 1}",
                        stage = "ROUND ROBIN",
                        round = roundIndex + 1,
                        matchNumber = pairIndex + 1,
                        playerAId = a,
                        playerBId = b
                    )
                }
            }
            // Keep first participant fixed; rotate the remaining circle clockwise.
            val last = slots.removeAt(slots.lastIndex)
            slots.add(1, last)
        }
        return result
    }

    /** Standings are derived only from completed, non-draw matches. Win = 3 points. */
    fun roundRobinStandings(participantIds: List<String>, fixtures: List<Fixture>): List<Standing> {
        val stats = participantIds.distinct().associateWith {
            intArrayOf(0, 0, 0, 0, 0, 0) // played, wins, losses, scored, conceded, points
        }.toMutableMap()
        fixtures.filter { it.status == "COMPLETED" && it.winnerId != null && it.playerAId.isNotBlank() && it.playerBId.isNotBlank() }
            .forEach { m ->
                val a = stats[m.playerAId] ?: return@forEach
                val b = stats[m.playerBId] ?: return@forEach
                a[0]++; b[0]++
                a[3] += m.scoreA; a[4] += m.scoreB
                b[3] += m.scoreB; b[4] += m.scoreA
                if (m.winnerId == m.playerAId) { a[1]++; b[2]++; a[5] += 3 }
                else if (m.winnerId == m.playerBId) { b[1]++; a[2]++; b[5] += 3 }
            }
        return stats.map { (id, s) ->
            Standing(id, s[0], s[1], s[2], s[3], s[4], s[5])
        }.sortedWith(compareByDescending<Standing> { it.points }
            .thenByDescending { it.wins }
            .thenByDescending { it.pointsFor - it.pointsAgainst }
            .thenByDescending { it.pointsFor })
    }

    /**
     * Initial Double Elimination winners bracket. This is intentionally separate
     * from the SE bracket constructor. Subsequent winners/losers routing is
     * determined from fixture outcomes by the operator-facing controller.
     */
    fun doubleEliminationOpeningRound(participantIds: List<String>, shuffle: Boolean = true): List<Fixture> {
        val players = participantIds.distinct().filter(String::isNotBlank)
        require(players.size in 2..64) { "Double Elimination membutuhkan 2–64 peserta unik." }
        val order = if (shuffle) players.shuffled() else players
        val bracketSize = Integer.highestOneBit(order.size - 1) shl 1
        val byeCount = bracketSize - order.size
        val fixtures = mutableListOf<Fixture>()
        var index = 0
        repeat(bracketSize / 2) { match ->
            val a = order[index++]
            val hasBye = match < byeCount
            val b = if (hasBye) "BYE" else order[index++]
            fixtures += Fixture(
                id = "DE-W-R1-M${match + 1}",
                stage = "WINNERS BRACKET",
                round = 1,
                matchNumber = match + 1,
                playerAId = a,
                playerBId = b,
                status = if (hasBye) "COMPLETED" else "UPCOMING",
                winnerId = if (hasBye) a else null
            )
        }
        return fixtures
    }

    /** Double-elimination champion requires the grand final and, if needed, reset final. */
    fun doubleEliminationChampion(fixtures: List<Fixture>): String? {
        val grandFinal = fixtures.firstOrNull { it.stage == "GRAND FINAL" && it.status == "COMPLETED" }
            ?: return null
        val winnersChampion = fixtures.firstOrNull { it.stage == "WINNERS FINAL" && it.status == "COMPLETED" }?.winnerId
        val losersChampion = fixtures.firstOrNull { it.stage == "LOSERS FINAL" && it.status == "COMPLETED" }?.winnerId
        if (winnersChampion.isNullOrBlank() || losersChampion.isNullOrBlank()) return grandFinal.winnerId
        // Winners-bracket champion has only one loss: winning GF ends the event.
        if (grandFinal.winnerId == winnersChampion) return winnersChampion
        // Losers-bracket champion gave the WB champion its first loss; reset GF decides.
        return fixtures.firstOrNull { it.stage == "RESET FINAL" && it.status == "COMPLETED" }?.winnerId
    }
}
