package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaBoss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaFx
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaWaves
import com.eastcompany.eastsub.eastBossPlugin.config.ConfigSection
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Facing
import com.eastcompany.eastsub.eastBossPlugin.skill.util.TargetFinder

/**
 * 飛ぶ斬撃: その場で水平に薙いで、三日月の斬撃を飛ばす（[AlphaWaves]）。
 * releases の "tick:low" は地面すれすれ（跳んでかわす）、"tick:high" は頭の高さ（しゃがんでかわす）。
 * 放つ cue-lead-ticks 前に刃が白く光る（ジャストガードもできる）。斬撃が消えるまで技は終わらない（学習で、かわされたかを数えるため）。
 */
class AlphaWaveSkill(
    override val id: String,
    private val settings: Settings,
    private val alpha: AlphaBoss,
) : BossSkill {

    data class Release(val tick: Int, val high: Boolean)

    data class Settings(
        val weight: Int,
        val animation: String,
        val minRange: Double,
        val range: Double,
        val endTicks: Int,
        val cueLead: Int,
        val releases: List<Release>,
        val speed: Double,
        val maxRange: Double,
        val halfWidth: Double,
        val lowTop: Double,
        val highBottom: Double,
        val highTop: Double,
        val damage: Double,
    ) {
        companion object {
            fun load(section: ConfigSection): Settings = Settings(
                weight = section.int(Names.SkillConfig.WEIGHT, 2),
                animation = section.string(Names.SkillConfig.ANIMATION, "wave_low"),
                minRange = section.double(Names.SkillConfig.MIN_RANGE, 0.0),
                range = section.double(Names.SkillConfig.RANGE, 16.0),
                endTicks = section.int(Names.SkillConfig.END_TICKS, 18).coerceAtLeast(1),
                cueLead = section.int(Names.SkillConfig.CUE_LEAD_TICKS, 5).coerceAtLeast(1),
                releases = section.stringList(Names.SkillConfig.RELEASES).mapNotNull { parse(it) }.ifEmpty { listOf(Release(9, false)) },
                speed = section.double(Names.SkillConfig.SPEED, 0.9).coerceAtLeast(0.1),
                maxRange = section.double(Names.SkillConfig.MAX_RANGE, 20.0),
                halfWidth = section.double(Names.SkillConfig.HIT_WIDTH, 1.8),
                lowTop = section.double(Names.SkillConfig.LOW_TOP, 0.9),
                highBottom = section.double(Names.SkillConfig.HIGH_BOTTOM, 1.55),
                highTop = section.double(Names.SkillConfig.HIGH_TOP, 2.4),
                damage = section.double(Names.SkillConfig.DAMAGE, 3.5),
            )

            private fun parse(raw: String): Release? {
                val parts = raw.split(':')
                val tick = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
                val high = parts.getOrNull(1)?.trim()?.equals("high", ignoreCase = true) ?: false
                return Release(tick, high)
            }
        }
    }

    override val weight: Int get() = settings.weight

    private var tick = 0
    private var extra = 0

    override fun canStart(boss: Boss): Boolean {
        val t = TargetFinder.findNearest(boss, settings.range) ?: return false
        return t.location.distance(boss.entity.location) >= settings.minRange
    }

    override fun start(boss: Boss) {
        tick = 0
        extra = 0
        val target = alpha.mainTarget()
        alpha.beginMove(id, target)
        Facing.faceTarget(boss, target)
        boss.playOnce(settings.animation)
    }

    override fun tick(boss: Boss): Boolean {
        if (tick < settings.endTicks) {
            val firstRelease = settings.releases.minOf { it.tick }
            if (tick <= firstRelease) Facing.faceTarget(boss, alpha.mainTarget())
            for (r in settings.releases) {
                if (tick == (r.tick - settings.cueLead).coerceAtLeast(0)) {
                    alpha.edgeGlow(true, false)
                    AlphaFx.cue(alpha.bladeTip() ?: boss.entity.location.add(0.0, 1.0, 0.0), false)
                }
                if (tick == r.tick) release(boss, r.high)
                if (tick == r.tick + 2) alpha.edgeGlow(false, false)
            }
            tick++
            return false
        }
        // 斬撃が消えるまで待つ（最大 40tick）
        return !alpha.waves.isFlying(this) || ++extra > 40
    }

    override fun stop(boss: Boss) {
        alpha.edgeGlow(false, false)
        alpha.endMove(id)
    }

    private fun release(boss: Boss, high: Boolean) {
        val forward = Facing.forward(boss.entity)
        val from = boss.entity.location.add(forward.clone().multiply(0.8))
        val spec = AlphaWaves.Spec(
            speed = settings.speed,
            range = settings.maxRange,
            halfWidth = settings.halfWidth,
            bottom = if (high) settings.highBottom else 0.0,
            top = if (high) settings.highTop else settings.lowTop,
            damage = settings.damage,
            high = high,
            moveId = id,
        )
        alpha.waves.fire(from, forward, spec, this)
    }
}
