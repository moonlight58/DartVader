package com.dartvader.app

import android.content.Context
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** v = total lancé, d = points réellement retirés du score, bounce = rebond. */
data class Turn(
    val p: Int,
    val darts: List<Int>,
    val multipliers: List<Int> = darts.map { 1 },
    val bust: Boolean,
    val d: Int,
    val bounce: Boolean = false
) {
    val v: Int get() = darts.sum()
}

data class Game(
    val id: Long,
    val start: Int,
    val startIn: Int = 1, // 1 = Straight, 2 = Double, 3 = Triple
    val endOut: Int = 1,  // 1 = Straight, 2 = Double, 3 = Triple
    val dbl: Boolean = endOut == 2,
    val names: List<String>,
    val log: List<Turn> = emptyList(),
    val cur: Int = 0,
    val done: Boolean = false,
    val win: Int = -1,
    val ts: Long = System.currentTimeMillis()
) {
    fun rem(i: Int): Int {
        var score = start
        var started = (startIn == 1)

        log.filter { it.p == i && !it.bust }.forEach { turn ->
            for ((idx, d) in turn.darts.withIndex()) {
                val mult = turn.multipliers.getOrElse(idx) { 1 }
                if (!started) {
                    if ((startIn == 2 && mult == 2) || (startIn == 3 && mult == 3)) {
                        started = true
                    } else {
                        continue
                    }
                }
                if (score == 0) break
                val bounce = d > score
                score = if (bounce) d - score else score - d
            }
        }
        return score
    }
    fun hasStarted(i: Int): Boolean {
        if (startIn == 1) return true
        return log.any { it.p == i && !it.bust && it.multipliers.any { m -> m == startIn } }
    }
    fun turns(i: Int) = log.filter { it.p == i }
    fun avg(i: Int): Double {
        val t = turns(i)
        return if (t.isEmpty()) 0.0 else t.sumOf { it.v }.toDouble() / t.size
    }
    fun best(i: Int) = turns(i).maxOfOrNull { it.v } ?: 0
}

private fun Game.toJson() = JSONObject()
    .put("id", id).put("start", start).put("startIn", startIn).put("endOut", endOut).put("dbl", endOut == 2)
    .put("names", JSONArray(names))
    .put("cur", cur).put("done", done).put("win", win).put("ts", ts)
    .put("log", JSONArray(log.map { JSONArray(listOf(it.p, JSONArray(it.darts), JSONArray(it.multipliers), it.bust, it.d, it.bounce)) }))

private fun gameOf(o: JSONObject): Game {
    val id = o.getLong("id")
    val start = o.getInt("start")
    val dbl = o.optBoolean("dbl", false)
    val endOut = o.optInt("endOut", if (dbl) 2 else 1)
    val startIn = o.optInt("startIn", 1)
    val n = o.getJSONArray("names")
    val l = o.getJSONArray("log")
    return Game(
        id, start, startIn, endOut, endOut == 2,
        List(n.length()) { n.getString(it) },
        List(l.length()) { i ->
            l.getJSONArray(i).let { arr ->
                val p = arr.getInt(0)
                val second = arr.get(1)
                val darts = mutableListOf<Int>()
                val multipliers = mutableListOf<Int>()

                var idxAfterDarts = 2
                if (second is JSONArray) {
                    for (j in 0 until second.length()) {
                        darts.add(second.getInt(j))
                    }
                } else {
                    darts.add(arr.getInt(1))
                }

                if (arr.length() > 2 && arr.get(2) is JSONArray) {
                    val mArr = arr.getJSONArray(2)
                    for (j in 0 until mArr.length()) {
                        multipliers.add(mArr.getInt(j))
                    }
                    idxAfterDarts = 3
                } else {
                    multipliers.addAll(darts.map { 1 })
                }

                val bust = arr.optBoolean(idxAfterDarts, false)
                val d = arr.optInt(idxAfterDarts + 1, darts.sum())
                val bounce = arr.optBoolean(idxAfterDarts + 2, false)

                Turn(p, darts, multipliers, bust, d, bounce)
            }
        },
        o.getInt("cur"), o.getBoolean("done"), o.getInt("win"), o.getLong("ts")
    )
}

/** État de l'appli, sauvegardé dans des fichiers JSON et SharedPreferences. */
class Store(private val ctx: Context) {
    private val sp = ctx.getSharedPreferences("darts", Context.MODE_PRIVATE)

    private fun saveFile(filename: String, content: String) {
        runCatching {
            val file = File(ctx.filesDir, filename)
            val tempFile = File(ctx.filesDir, "$filename.tmp")
            tempFile.writeText(content, Charsets.UTF_8)
            if (tempFile.exists()) {
                if (file.exists()) file.delete()
                tempFile.renameTo(file)
            }
        }
    }

    private fun loadGame(filename: String, spKey: String): Game? {
        val jsonStr = runCatching {
            val file = File(ctx.filesDir, filename)
            if (file.exists() && file.length() > 0) file.readText(Charsets.UTF_8) else sp.getString(spKey, null)
        }.getOrNull() ?: sp.getString(spKey, null)

        return jsonStr?.let { s ->
            runCatching { gameOf(JSONObject(s)) }.getOrNull()
        }
    }

    private fun loadGames(filename: String, spKey: String): List<Game> {
        val jsonStr = runCatching {
            val file = File(ctx.filesDir, filename)
            if (file.exists() && file.length() > 0) file.readText(Charsets.UTF_8) else sp.getString(spKey, null)
        }.getOrNull() ?: sp.getString(spKey, null)

        return jsonStr?.let { s ->
            runCatching {
                val array = JSONArray(s)
                val list = mutableListOf<Game>()
                for (i in 0 until array.length()) {
                    runCatching {
                        list.add(gameOf(array.getJSONObject(i)))
                    }
                }
                list
            }.getOrNull()
        } ?: emptyList()
    }

    var active by mutableStateOf(loadGame("active.json", "active"))
    var paused by mutableStateOf(loadGames("paused.json", "paused"))
    var history by mutableStateOf(loadGames("history.json", "history"))
    var start by mutableStateOf(sp.getInt("start", 501))
    var startIn by mutableStateOf(sp.getInt("startIn", 1))
    var endOut by mutableStateOf(sp.getInt("endOut", sp.getBoolean("dbl", false).let { if (it) 2 else 1 }))
    var randomizeOrder by mutableStateOf(sp.getBoolean("randomizeOrder", false))
    var names by mutableStateOf(
        sp.getString("names", null)?.let { s ->
            runCatching { JSONArray(s).let { a -> List(a.length()) { a.getString(it) } } }.getOrNull()
        } ?: listOf("Joueur 1", "Joueur 2")
    )
    var style by mutableStateOf(
        runCatching { AppStyle.valueOf(sp.getString("style", null)!!) }.getOrDefault(AppStyle.BAUHAUS)
    )

    fun save() {
        val activeJson = active?.toJson()?.toString()
        val pausedJson = JSONArray(paused.map { it.toJson() }).toString()
        val historyJson = JSONArray(history.map { it.toJson() }).toString()

        sp.edit()
            .putString("active", activeJson)
            .putString("paused", pausedJson)
            .putString("history", historyJson)
            .putInt("start", start).putInt("startIn", startIn).putInt("endOut", endOut)
            .putBoolean("randomizeOrder", randomizeOrder)
            .putString("names", JSONArray(names).toString())
            .putString("style", style.name)
            .commit()

        saveFile("active.json", activeJson ?: "")
        saveFile("paused.json", pausedJson)
        saveFile("history.json", historyJson)
    }

    fun newGame() {
        names = names.mapIndexed { i, n -> n.trim().ifEmpty { "Joueur ${i + 1}" } }
        val gameNames = if (randomizeOrder) names.shuffled() else names
        active = Game(System.currentTimeMillis(), start, startIn, endOut, endOut == 2, gameNames)
        save()
    }

    fun rematch() {
        val g = active ?: return
        val gameNames = if (randomizeOrder) names.mapIndexed { i, n -> n.trim().ifEmpty { "Joueur ${i + 1}" } }.shuffled() else g.names
        active = Game(System.currentTimeMillis(), g.start, g.startIn, g.endOut, g.endOut == 2, gameNames)
        save()
    }

    /** [darts] = liste des fléchettes, [multipliers] = multiplicateurs (1, 2, 3). */
    fun submit(darts: List<Int>, multipliers: List<Int>) {
        val g = active ?: return
        if (darts.isEmpty()) return

        var curScore = g.start
        var started = (g.startIn == 1)
        g.log.filter { it.p == g.cur && !it.bust }.forEach { turn ->
            for ((idx, d) in turn.darts.withIndex()) {
                val mult = turn.multipliers.getOrElse(idx) { 1 }
                if (!started) {
                    if ((g.startIn == 2 && mult == 2) || (g.startIn == 3 && mult == 3)) {
                        started = true
                    } else {
                        continue
                    }
                }
                if (curScore == 0) break
                val bounce = d > curScore
                curScore = if (bounce) d - curScore else curScore - d
            }
        }

        val startRem = curScore
        var workingScore = startRem
        var workingStarted = started
        var bust = false
        val processedDarts = mutableListOf<Int>()
        val processedMultipliers = mutableListOf<Int>()
        var anyBounce = false

        for ((idx, d) in darts.withIndex()) {
            val mult = multipliers.getOrElse(idx) { 1 }

            if (!workingStarted) {
                if ((g.startIn == 2 && mult == 2) || (g.startIn == 3 && mult == 3)) {
                    workingStarted = true
                } else {
                    processedDarts.add(d)
                    processedMultipliers.add(mult)
                    continue
                }
            }

            if (workingScore == 0) break
            processedDarts.add(d)
            processedMultipliers.add(mult)
            val bounce = d > workingScore
            if (bounce) anyBounce = true

            workingScore = if (bounce) {
                d - workingScore
            } else {
                workingScore - d
            }

            if (workingScore == 0) {
                if (g.endOut == 2 && mult != 2) {
                    bust = true
                } else if (g.endOut == 3 && mult != 3) {
                    bust = true
                }
                break
            } else if (g.endOut == 2 && workingScore == 1) {
                bust = true
                break
            } else if (g.endOut == 3 && (workingScore == 1 || workingScore == 2)) {
                bust = true
                break
            }
        }

        val pointsRemoved = if (bust || !workingStarted) 0 else (startRem - workingScore)
        val won = !bust && workingStarted && workingScore == 0

        val newTurn = Turn(
            p = g.cur,
            darts = processedDarts,
            multipliers = processedMultipliers,
            bust = bust,
            d = pointsRemoved,
            bounce = anyBounce && !bust
        )

        val n = g.copy(
            log = g.log + newTurn,
            done = won,
            win = if (won) g.cur else -1,
            cur = if (won) g.cur else (g.cur + 1) % g.names.size
        )
        if (won) history = listOf(n) + history
        active = n
        save()
    }

    fun undo() {
        val g = active ?: return
        if (g.log.isEmpty()) return
        if (g.done) history = history.filter { it.id != g.id }
        active = g.copy(log = g.log.dropLast(1), cur = g.log.last().p, done = false, win = -1)
        save()
    }

    fun pause() {
        val g = active ?: return
        paused = listOf(g.copy(ts = System.currentTimeMillis())) + paused
        active = null
        save()
    }

    fun resume(id: Long) {
        val p = paused.find { it.id == id } ?: return
        val cur = active
        paused = paused.filter { it.id != id }
        if (cur != null && !cur.done) paused = listOf(cur) + paused
        active = p
        save()
    }

    fun deletePaused(id: Long) { paused = paused.filter { it.id != id }; save() }
    fun deleteHistory(id: Long) { history = history.filter { it.id != id }; save() }
    fun abandon() { active = null; save() }
}
