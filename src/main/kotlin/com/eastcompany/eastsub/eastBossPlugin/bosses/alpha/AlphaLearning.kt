package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.config.ConfigFile
import java.util.UUID

/**
 * アルファの学習。相手（プレイヤー）ごと・技ごとに「その技がどれだけ通ったか」を覚え、通りやすい技ほど選ぶ。
 *
 * - 技が当たる・ふつうのガード・かわされる（何も起きずに技が終わった）・ジャストガードされる、で点を付ける
 *   （extra.learning.score-*。当たる 1.0 → ジャストガード 0.0）
 * - 通りやすさ = (点の合計 + prior × prior-rate) / (回数 + prior)。初めは prior-rate から始まり、回数が増えるほど実際の値に寄る
 * - 選ぶ重みの倍率 = min-multiplier 〜 max-multiplier を、通りやすさ 0 〜 1 で割り振ったもの
 * - 見抜き: 回数が read-min-tries 以上で、通りやすさが read-rate 以上になった技を初めて見つけたら知らせる
 *   （その技をその相手に read-repeat 回続けて出す。[AlphaBoss.onRead]）
 *
 * 覚えるのはその戦いの間だけ（ボスが消えると忘れる）。
 */
class AlphaLearning(config: ConfigFile) {

    /** 技が相手にどうなったか */
    enum class Outcome { HIT, GUARD, EVADE, JUST_GUARD }

    private class Stat {
        var tries = 0
        var score = 0.0
    }

    private val prior = config.double(Names.BossConfig.LEARN_PRIOR, 2.0).coerceAtLeast(0.1)
    private val priorRate = config.double(Names.BossConfig.LEARN_PRIOR_RATE, 0.4).coerceIn(0.0, 1.0)
    private val minMultiplier = config.double(Names.BossConfig.LEARN_MIN_MULTIPLIER, 0.35).coerceAtLeast(0.0)
    private val maxMultiplier = config.double(Names.BossConfig.LEARN_MAX_MULTIPLIER, 2.6).coerceAtLeast(minMultiplier)
    private val scores = mapOf(
        Outcome.HIT to config.double(Names.BossConfig.LEARN_SCORE_HIT, 1.0),
        Outcome.GUARD to config.double(Names.BossConfig.LEARN_SCORE_GUARD, 0.5),
        Outcome.EVADE to config.double(Names.BossConfig.LEARN_SCORE_EVADE, 0.25),
        Outcome.JUST_GUARD to config.double(Names.BossConfig.LEARN_SCORE_JUST_GUARD, 0.0),
    )
    private val readMinTries = config.int(Names.BossConfig.READ_MIN_TRIES, 3).coerceAtLeast(1)
    private val readRate = config.double(Names.BossConfig.READ_RATE, 0.6)

    /** 相手 → 技ID → 記録 */
    private val stats = HashMap<UUID, HashMap<String, Stat>>()

    /** 見抜いたことを知らせた（相手, 技ID） */
    private val announced = HashSet<Pair<UUID, String>>()

    // ---- 技の最中: 何も起きなかったら「かわされた」にする ----
    private var activeMove: String? = null
    private var activeTarget: UUID? = null
    private var touched = false

    /** 今出している技（学習に数える技だけ。演出・移動は null） */
    val currentMove: String? get() = activeMove

    /** 技を始めた（target = 主に狙った相手） */
    fun begin(move: String, target: UUID?) {
        activeMove = move
        activeTarget = target
        touched = false
    }

    /**
     * 技が終わった。主に狙った相手に何も起きていなければ「かわされた」として数える。
     * @return 見抜いた相手と技（あれば）
     */
    fun end(move: String): Pair<UUID, String>? {
        if (activeMove != move) return null
        val target = activeTarget
        val untouched = !touched
        activeMove = null
        activeTarget = null
        if (untouched && target != null) return record(target, move, Outcome.EVADE)
        return null
    }

    /**
     * 結果を記録する。
     * @return この記録で初めて見抜いたら (相手, 技ID)
     */
    fun record(player: UUID, move: String, outcome: Outcome): Pair<UUID, String>? {
        if (move == activeMove && player == activeTarget) touched = true
        val stat = stats.getOrPut(player) { HashMap() }.getOrPut(move) { Stat() }
        stat.tries++
        stat.score += scores[outcome] ?: 0.0
        if (outcome != Outcome.HIT) return null
        if (stat.tries < readMinTries || rate(player, move) < readRate) return null
        return if (announced.add(player to move)) player to move else null
    }

    /** 通りやすさ（0〜1） */
    fun rate(player: UUID, move: String): Double {
        val stat = stats[player]?.get(move)
        val tries = stat?.tries ?: 0
        val score = stat?.score ?: 0.0
        return ((score + prior * priorRate) / (tries + prior)).coerceIn(0.0, 1.0)
    }

    /** 選ぶ重みの倍率（通りやすいほど大きい） */
    fun multiplier(player: UUID?, move: String): Double {
        if (player == null) return 1.0
        return minMultiplier + (maxMultiplier - minMultiplier) * rate(player, move)
    }

    /** 何回試したか */
    fun tries(player: UUID, move: String): Int = stats[player]?.get(move)?.tries ?: 0

    /** その相手にいちばん通っている技（候補の中から。試した回数が足りない技は除く） */
    fun bestMoves(player: UUID, candidates: Collection<String>, count: Int): List<String> =
        candidates.filter { tries(player, it) >= 1 }
            .sortedByDescending { rate(player, it) }
            .take(count)

    /** その相手がどれだけ読まれているか（試した技の通りやすさを回数で重み付けした平均） */
    fun exposure(player: UUID): Double {
        val m = stats[player] ?: return 0.0
        val total = m.values.sumOf { it.tries }
        if (total == 0) return 0.0
        return m.entries.sumOf { (move, s) -> rate(player, move) * s.tries } / total
    }

    /** 抜けた人などの記録を消す */
    fun forget(player: UUID) {
        stats.remove(player)
        announced.removeIf { it.first == player }
    }
}
