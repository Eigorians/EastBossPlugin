package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaBoss
import com.eastcompany.eastsub.eastBossPlugin.config.ConfigSection
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import org.bukkit.Particle

/**
 * 崩れ: 体勢が満タンになると、刀を弾かれてよろめき、膝をついて肩で息をする（全員の攻撃が通る大きな隙）。
 *
 *   start-animation（start-ticks）→ loop-animation（duration-ticks）→ recover-animation（recover-ticks）
 *
 * 崩れている間に受けるダメージの倍率は extra.posture（[AlphaBoss]）。終わると体勢は 0 に戻る。
 */
class AlphaBrokenSkill(
    override val id: String,
    private val settings: Settings,
    private val alpha: AlphaBoss,
) : BossSkill {

    data class Settings(
        val startAnimation: String,
        val startTicks: Int,
        val loopAnimation: String,
        val durationTicks: Int,
        val recoverAnimation: String,
        val recoverTicks: Int,
    ) {
        companion object {
            fun load(section: ConfigSection): Settings = Settings(
                startAnimation = section.string(Names.SkillConfig.START_ANIMATION, "broken_start"),
                startTicks = section.int(Names.SkillConfig.START_TICKS, 10),
                loopAnimation = section.string(Names.SkillConfig.LOOP_ANIMATION, "broken"),
                durationTicks = section.int(Names.SkillConfig.DURATION_TICKS, 80),
                recoverAnimation = section.string(Names.SkillConfig.RECOVER_ANIMATION, "recover"),
                recoverTicks = section.int(Names.SkillConfig.RECOVER_TICKS, 12),
            )
        }
    }

    override val weight: Int get() = 0

    private var tick = 0

    override fun canStart(boss: Boss): Boolean = true

    override fun start(boss: Boss) {
        tick = 0
        alpha.setBroken(true)
        boss.playOnce(settings.startAnimation)
    }

    override fun tick(boss: Boss): Boolean {
        val loopStart = settings.startTicks
        val recoverStart = loopStart + settings.durationTicks
        if (tick == loopStart) boss.playLoop(settings.loopAnimation, lerpTicks = 2)
        if (tick == recoverStart) {
            boss.stopAnimation(settings.loopAnimation)
            boss.playOnce(settings.recoverAnimation)
            alpha.setBroken(false)
        }
        if (tick in loopStart until recoverStart && tick % 6 == 0) {
            // 肩で息をする白い息
            val at = boss.entity.location.add(0.0, boss.entity.height * 0.7, 0.0).add(boss.entity.location.direction.setY(0).multiply(0.4))
            at.world.spawnParticle(Particle.CLOUD, at, 2, 0.08, 0.05, 0.08, 0.01)
        }
        tick++
        return tick >= recoverStart + settings.recoverTicks
    }

    override fun stop(boss: Boss) {
        boss.stopAnimation(settings.loopAnimation)
        alpha.setBroken(false)
    }
}
