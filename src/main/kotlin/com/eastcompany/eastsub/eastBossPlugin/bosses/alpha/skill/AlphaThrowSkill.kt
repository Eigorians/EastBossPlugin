package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaBoss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaFx
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaKatana
import com.eastcompany.eastsub.eastBossPlugin.config.ConfigSection
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Facing
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Ground
import com.eastcompany.eastsub.eastBossPlugin.skill.util.TargetFinder

/**
 * バックステップからの剣投げ。
 *
 *   0 〜 backstep-ticks   … 後ろへ跳び退く（backstep-speed ブロック/tick）
 *   release-ticks         … 刀を横手で投げる（刀を隠し、[AlphaKatana] を飛ばす。投げる cue-lead-ticks 前に刃が光る）
 *   その後                … 素手の構え（wait-animation）で刀が戻るのを待つ。戻ってきたらつかむ（catch-animation）
 *
 * 刀を行きか帰りでジャストガードして弾くと、刀は地面に刺さり、アルファは素手になる（[AlphaBoss.onKatanaStuck]）。
 * そのときはこの技はすぐ終わる。
 */
class AlphaThrowSkill(
    override val id: String,
    private val settings: Settings,
    private val alpha: AlphaBoss,
) : BossSkill {

    data class Settings(
        val weight: Int,
        val minRange: Double,
        val range: Double,
        val animation: String,
        val backstepTicks: Int,
        val backstepSpeed: Double,
        val releaseTick: Int,
        val cueLead: Int,
        val waitAnimation: String,
        val catchAnimation: String,
        val catchTicks: Int,
        val spec: AlphaKatana.Spec,
    ) {
        companion object {
            fun load(id: String, section: ConfigSection): Settings = Settings(
                weight = section.int(Names.SkillConfig.WEIGHT, 2),
                minRange = section.double(Names.SkillConfig.MIN_RANGE, 3.0),
                range = section.double(Names.SkillConfig.RANGE, 16.0),
                animation = section.string(Names.SkillConfig.ANIMATION, "backstep_throw"),
                backstepTicks = section.int(Names.SkillConfig.BACKSTEP_TICKS, 6),
                backstepSpeed = section.double(Names.SkillConfig.BACKSTEP_SPEED, 0.5),
                releaseTick = section.int(Names.SkillConfig.RELEASE_TICKS, 8),
                cueLead = section.int(Names.SkillConfig.CUE_LEAD_TICKS, 5).coerceAtLeast(1),
                waitAnimation = section.string(Names.SkillConfig.WAIT_ANIMATION, "unarmed"),
                catchAnimation = section.string(Names.SkillConfig.CATCH_ANIMATION, "catch"),
                catchTicks = section.int(Names.SkillConfig.CATCH_TICKS, 10),
                spec = AlphaKatana.Spec(
                    speed = section.double(Names.SkillConfig.SPEED, 0.9),
                    returnSpeed = section.double(Names.SkillConfig.RETURN_SPEED, 1.0),
                    maxDistance = section.double(Names.SkillConfig.MAX_DISTANCE, 16.0),
                    overshoot = section.double(Names.SkillConfig.OVERSHOOT, 4.0),
                    hitRadius = section.double(Names.SkillConfig.HIT_RADIUS, 1.1),
                    reflectRadius = section.double(Names.SkillConfig.REFLECT_RADIUS, 1.8),
                    damage = section.double(Names.SkillConfig.DAMAGE, 3.4),
                    moveId = id,
                ),
            )
        }
    }

    private enum class Phase { THROW, WAIT, CATCH }

    override val weight: Int get() = settings.weight

    private var phase = Phase.THROW
    private var tick = 0

    override fun canStart(boss: Boss): Boolean {
        if (alpha.katanaAway) return false
        val t = TargetFinder.findNearest(boss, settings.range) ?: return false
        return t.location.distance(boss.entity.location) >= settings.minRange
    }

    override fun start(boss: Boss) {
        phase = Phase.THROW
        tick = 0
        val target = alpha.mainTarget()
        alpha.beginMove(id, target)
        Facing.faceTarget(boss, target)
        boss.playOnce(settings.animation)
        AlphaFx.dashStart(boss.entity.location)
    }

    override fun tick(boss: Boss): Boolean {
        when (phase) {
            Phase.THROW -> {
                val target = alpha.mainTarget()
                Facing.faceTarget(boss, target)
                if (tick in 1..settings.backstepTicks) backstep(boss)
                if (tick == (settings.releaseTick - settings.cueLead).coerceAtLeast(0)) {
                    alpha.edgeGlow(true, false)
                    AlphaFx.cue(alpha.bladeTip() ?: boss.entity.location.add(0.0, 1.4, 0.0), false)
                }
                if (tick == settings.releaseTick) {
                    alpha.edgeGlow(false, false)
                    alpha.throwKatana(target, settings.spec)
                    AlphaFx.swing(boss.entity, false)
                    phase = Phase.WAIT
                    tick = 0
                    boss.playLoop(settings.waitAnimation, lerpTicks = 4)
                    return false
                }
            }
            Phase.WAIT -> {
                Facing.faceTarget(boss, alpha.mainTarget())
                when {
                    // 弾かれて地面に刺さった: 素手のまま次の技へ
                    alpha.isDisarmed -> return true
                    // 戻ってきてつかんだ
                    !alpha.katanaAway -> {
                        boss.stopAnimation(settings.waitAnimation)
                        boss.playOnce(settings.catchAnimation)
                        phase = Phase.CATCH
                        tick = 0
                        return false
                    }
                }
            }
            Phase.CATCH -> if (tick >= settings.catchTicks) return true
        }
        tick++
        return false
    }

    override fun stop(boss: Boss) {
        // 刀が刺さって素手になったときは、素手の構えをそのまま続ける（AlphaBoss.onKatanaStuck が流している）
        if (!alpha.isDisarmed) boss.stopAnimation(settings.waitAnimation)
        alpha.edgeGlow(false, false)
        alpha.endMove(id)
    }

    private fun backstep(boss: Boss) {
        val e = boss.entity
        val from = e.location
        val back = Facing.forward(e).multiply(-settings.backstepSpeed)
        val to = Ground.step(from.clone().add(back)) ?: return
        to.yaw = from.yaw
        to.pitch = 0f
        e.teleport(to)
        AlphaFx.stepDust(from)
    }
}
