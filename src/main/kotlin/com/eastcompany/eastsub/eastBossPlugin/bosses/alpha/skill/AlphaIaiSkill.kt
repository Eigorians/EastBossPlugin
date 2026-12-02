package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaBoss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaFx
import com.eastcompany.eastsub.eastBossPlugin.config.ConfigSection
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Facing
import com.eastcompany.eastsub.eastBossPlugin.skill.util.TargetFinder
import org.bukkit.entity.LivingEntity
import org.bukkit.event.entity.EntityDamageByEntityEvent

/**
 * 居合の構え（カウンター）。
 *
 *   構える（ready-animation・ready-animation-ticks）… 刀を左の腰へ納める（hide-tick で刀を隠し、鞘の柄を見せる）
 *   構えたまま（loop-animation・最大 hold-ticks）   … 足元に静かな気。この間に近接で殴られると（攻撃は弾く）→ 返し斬り
 *   返し斬り（counter-skill）… 殴った相手へ、抜きざまに斬り返す（赤い技。ジャストガードもガードも効かない）
 *   抜き打ち（draw-skill）   … 構えている間に誰も打ち込んでこなかったら、大きく踏み込んで薙ぐ（白い合図。ジャストガードできる）
 *
 * 返し斬り・抜き打ちの yml の draw-tick で刀を見せる（抜く）。構えを見たら手を止めるのが正解。
 */
class AlphaIaiSkill(
    override val id: String,
    private val settings: Settings,
    private val alpha: AlphaBoss,
    private val counter: AlphaStrikeSkill,
    private val draw: AlphaStrikeSkill,
) : BossSkill {

    data class Settings(
        val weight: Int,
        val range: Double,
        val readyAnimation: String,
        val readyTicks: Int,
        val hideTick: Int,
        val holdAnimation: String,
        val holdTicks: Int,
        val counterDrawTick: Int,
        val drawDrawTick: Int,
    ) {
        companion object {
            fun load(section: ConfigSection, counter: ConfigSection, draw: ConfigSection): Settings = Settings(
                weight = section.int(Names.SkillConfig.WEIGHT, 2),
                range = section.double(Names.SkillConfig.RANGE, 7.0),
                readyAnimation = section.string(Names.SkillConfig.READY_ANIMATION, "iai_ready"),
                readyTicks = section.int(Names.SkillConfig.READY_ANIMATION_TICKS, 12).coerceAtLeast(1),
                hideTick = section.int(Names.SkillConfig.HIDE_TICK, 6),
                holdAnimation = section.string(Names.SkillConfig.LOOP_ANIMATION, "iai_hold"),
                holdTicks = section.int(Names.SkillConfig.HOLD_TICKS, 40).coerceAtLeast(1),
                counterDrawTick = counter.int(Names.SkillConfig.DRAW_TICK, 1),
                drawDrawTick = draw.int(Names.SkillConfig.DRAW_TICK, 7),
            )
        }
    }

    private enum class Phase { READY, HOLD, STRIKE }

    override val weight: Int get() = settings.weight

    private var phase = Phase.READY
    private var tick = 0
    private var child: AlphaStrikeSkill? = null
    private var childTick = 0
    private var drawTick = 0

    /** 構えている間に近接で打ち込んできた相手（次の tick に返し斬り） */
    private var struckBy: LivingEntity? = null

    /** 構えたまま待っているか（このときに殴られると返し斬り） */
    val isHolding: Boolean get() = phase == Phase.HOLD

    override fun canStart(boss: Boss): Boolean = TargetFinder.findNearest(boss, settings.range) != null

    override fun start(boss: Boss) {
        phase = Phase.READY
        tick = 0
        child = null
        struckBy = null
        Facing.faceTarget(boss, alpha.mainTarget())
        boss.playOnce(settings.readyAnimation)
    }

    override fun tick(boss: Boss): Boolean {
        when (phase) {
            Phase.READY -> {
                Facing.faceTarget(boss, alpha.mainTarget())
                if (tick == settings.hideTick) {
                    alpha.setSheathed(true)
                    AlphaFx.sheathe(boss.entity.location)
                }
                if (++tick >= settings.readyTicks) {
                    phase = Phase.HOLD
                    tick = 0
                    boss.playLoop(settings.holdAnimation, lerpTicks = 2)
                }
            }
            Phase.HOLD -> {
                Facing.faceTarget(boss, alpha.mainTarget())
                AlphaFx.iaiAura(boss.entity.location, tick.toDouble() / settings.holdTicks)
                val attacker = struckBy?.takeIf { TargetFinder.isValidTarget(boss, it) }
                if (attacker != null) {
                    begin(boss, counter, settings.counterDrawTick, attacker)
                } else if (++tick >= settings.holdTicks) {
                    begin(boss, draw, settings.drawDrawTick, null)
                }
            }
            Phase.STRIKE -> {
                val c = child ?: return true
                if (childTick == drawTick) {
                    alpha.setSheathed(false)
                    AlphaFx.draw(boss.entity.location)
                }
                val soundTick = c.soundTick ?: childTick
                if (soundTick >= 0) childTick++
                if (c.tick(boss)) {
                    c.stop(boss)
                    child = null
                    return true
                }
            }
        }
        return false
    }

    override fun stop(boss: Boss) {
        boss.stopAnimation(settings.holdAnimation)
        child?.stop(boss)
        child = null
        alpha.focusTarget = null
        // 途中で止められたら（崩された・死んだ）刀を手に戻す
        alpha.setSheathed(false)
    }

    override fun modifyIncomingDamage(boss: Boss, event: EntityDamageByEntityEvent) {
        child?.modifyIncomingDamage(boss, event)
    }

    /** 構えている間に近接で打ち込まれた（攻撃そのものは [AlphaBoss] が弾く） */
    fun struck(attacker: LivingEntity) {
        if (phase == Phase.HOLD && struckBy == null) struckBy = attacker
    }

    private fun begin(boss: Boss, skill: AlphaStrikeSkill, drawAt: Int, focus: LivingEntity?) {
        boss.stopAnimation(settings.holdAnimation)
        phase = Phase.STRIKE
        childTick = 0
        drawTick = drawAt
        alpha.focusTarget = focus
        if (focus != null) Facing.faceTarget(boss, focus)
        child = skill
        skill.start(boss)
    }
}
