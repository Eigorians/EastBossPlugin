package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill

import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaBoss
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.common.ChainSkill
import org.bukkit.event.entity.EntityDamageByEntityEvent
import kotlin.random.Random

/**
 * アルファの連撃: 部品（[AlphaStrikeSkill]）を間を空けずにつなぐ。並びは出すたびに決め直し、
 * 今の標的に通りやすい部品ほど選ばれやすい（[AlphaBoss.learning]）。同じ部品は3回続けない。
 *
 * 見抜いた技が部品なら、その技から始める（[AlphaBoss.takeForced]）。
 */
class AlphaComboSkill(
    override val id: String,
    private val pieces: List<AlphaStrikeSkill>,
    private val minSteps: Int,
    private val maxSteps: Int,
    override val weight: Int,
    private val alpha: AlphaBoss,
) : BossSkill {

    init {
        require(pieces.isNotEmpty()) { "$id: 連撃の部品が1つもありません" }
    }

    private var inner: ChainSkill? = null

    /** 部品の ID（見抜いた技がこの連撃の部品か） */
    val pieceIds: Set<String> = pieces.map { it.id }.toSet()

    override fun canStart(boss: Boss): Boolean = pieces.any { it.canStart(boss) }

    override fun start(boss: Boss) {
        val chain = ChainSkill(id, order(boss), weight)
        inner = chain
        chain.start(boss)
    }

    override fun tick(boss: Boss): Boolean = inner?.tick(boss) ?: true

    override fun stop(boss: Boss) {
        inner?.stop(boss)
        inner = null
    }

    override fun modifyIncomingDamage(boss: Boss, event: EntityDamageByEntityEvent) {
        inner?.modifyIncomingDamage(boss, event)
    }

    /** 今の標的に対する、この連撃の通りやすさの倍率（部品の平均） */
    fun learnMultiplier(): Double {
        val t = alpha.mainTarget()?.uniqueId
        return pieces.map { alpha.learning.multiplier(t, it.id) }.average()
    }

    private fun order(boss: Boss): List<BossSkill> {
        val target = alpha.mainTarget()?.uniqueId
        val steps = ArrayList<AlphaStrikeSkill>()
        // 見抜いた部品から始める
        val forced = alpha.takeForced(pieceIds)
        if (forced != null) pieces.firstOrNull { it.id == forced }?.let { steps += it; steps += it }
        if (steps.isEmpty()) {
            val first = pieces.filter { it.canStart(boss) }.ifEmpty { pieces }
            steps += weighted(first, target)
        }
        val count = Random.nextInt(minSteps, maxOf(minSteps, maxSteps) + 1)
        while (steps.size < count) {
            val last2 = steps.takeLast(2)
            val choices = pieces.filterNot { p -> last2.size == 2 && last2.all { it === p } }.ifEmpty { pieces }
            steps += weighted(choices, target)
        }
        return steps
    }

    private fun weighted(choices: List<AlphaStrikeSkill>, target: java.util.UUID?): AlphaStrikeSkill {
        val weights = choices.map { it.weight.coerceAtLeast(1) * alpha.learning.multiplier(target, it.id) }
        var roll = Random.nextDouble(weights.sum())
        for ((i, c) in choices.withIndex()) {
            roll -= weights[i]
            if (roll < 0) return c
        }
        return choices.last()
    }
}
