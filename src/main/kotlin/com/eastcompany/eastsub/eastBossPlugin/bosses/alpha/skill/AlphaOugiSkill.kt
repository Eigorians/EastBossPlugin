package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaBoss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaFx
import com.eastcompany.eastsub.eastBossPlugin.config.ConfigSection
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.common.ChainSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Facing
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.entity.LivingEntity
import org.bukkit.event.entity.EntityDamageByEntityEvent

/**
 * 奥義（瀕死）: いちばん癖を読まれている相手（[AlphaLearning.exposure] が一番高い人）に向けて、
 *
 *   構え（animation・end-ticks）… 刀を顔の前に立て、flash-tick に刃が光り、その人にだけ鐘の音
 *   その人に一番通っている技を moves 回続ける（学習の記録から。足りなければ連撃の部品から）
 *   最後に刀を納め（sheathe-skill）、居合の一閃（draw-skill。draw-tick で抜く）
 *
 * 全部その人を狙う（[AlphaBoss.focusTarget]）。どれもジャストガードできる。
 */
class AlphaOugiSkill(
    override val id: String,
    private val settings: Settings,
    private val alpha: AlphaBoss,
    /** 続けて出す候補（技ID → 技） */
    private val candidates: Map<String, AlphaStrikeSkill>,
    private val finale: AlphaStrikeSkill,
) : BossSkill {

    data class Settings(
        val weight: Int,
        val range: Double,
        val animation: String,
        val endTicks: Int,
        val flashTick: Int,
        val moves: Int,
        val sheatheAnimation: String,
        val sheatheTicks: Int,
        val hideTick: Int,
        val drawTick: Int,
    ) {
        companion object {
            fun load(section: ConfigSection, finale: ConfigSection): Settings = Settings(
                weight = section.int(Names.SkillConfig.WEIGHT, 1),
                range = section.double(Names.SkillConfig.RANGE, 12.0),
                animation = section.string(Names.SkillConfig.ANIMATION, "ougi_ready"),
                endTicks = section.int(Names.SkillConfig.END_TICKS, 24),
                flashTick = section.int(Names.SkillConfig.FLASH_TICK, 18),
                moves = section.int(Names.SkillConfig.COUNT, 3).coerceAtLeast(1),
                sheatheAnimation = section.string(Names.SkillConfig.READY_ANIMATION, "iai_ready"),
                sheatheTicks = section.int(Names.SkillConfig.READY_ANIMATION_TICKS, 12),
                hideTick = section.int(Names.SkillConfig.HIDE_TICK, 6),
                drawTick = finale.int(Names.SkillConfig.DRAW_TICK, 7),
            )
        }
    }

    override val weight: Int get() = settings.weight

    private var inner: ChainSkill? = null

    override fun canStart(boss: Boss): Boolean = alpha.pickTarget(settings.range) != null

    override fun start(boss: Boss) {
        val target = alpha.mostExposedTarget(settings.range) ?: alpha.mainTarget()
        alpha.focusTarget = target
        val steps = ArrayList<BossSkill>()
        steps += Intro(target)
        val best = target?.let { alpha.learning.bestMoves(it.uniqueId, candidates.keys, settings.moves) }.orEmpty()
        val chosen = best.mapNotNull { candidates[it] }.toMutableList()
        while (chosen.size < settings.moves) chosen += candidates.values.random()
        steps += chosen
        steps += Sheathe()
        steps += Draw()
        val chain = ChainSkill(id, steps, weight)
        inner = chain
        chain.start(boss)
    }

    override fun tick(boss: Boss): Boolean = inner?.tick(boss) ?: true

    override fun stop(boss: Boss) {
        inner?.stop(boss)
        inner = null
        alpha.focusTarget = null
        alpha.setSheathed(false)
    }

    override fun modifyIncomingDamage(boss: Boss, event: EntityDamageByEntityEvent) {
        inner?.modifyIncomingDamage(boss, event)
    }

    /** 構え: 刀を顔の前に立て、狙った相手にだけ鐘を鳴らす */
    private inner class Intro(private val target: LivingEntity?) : BossSkill {
        override val id: String get() = this@AlphaOugiSkill.id
        private var tick = 0
        override fun canStart(boss: Boss) = true
        override fun start(boss: Boss) {
            tick = 0
            Facing.faceTarget(boss, target)
            boss.playOnce(settings.animation)
        }

        override fun tick(boss: Boss): Boolean {
            Facing.faceTarget(boss, target)
            if (tick == settings.flashTick) {
                alpha.edgeGlow(true, false)
                alpha.showRead(30)
                val at = alpha.bladeTip() ?: boss.entity.location.add(0.0, 1.6, 0.0)
                AlphaFx.cue(at, false)
                AlphaFx.petals(boss.entity.location.add(0.0, 1.0, 0.0), 30, 0.8)
                (target as? org.bukkit.entity.Player)?.let {
                    it.playSound(it.location, Sound.BLOCK_BELL_RESONATE, SoundCategory.HOSTILE, 1.4f, 0.8f)
                    it.playSound(it.location, Sound.BLOCK_BELL_USE, SoundCategory.HOSTILE, 1.2f, 0.6f)
                }
            }
            if (tick == settings.flashTick + 6) alpha.edgeGlow(false, false)
            tick++
            return tick >= settings.endTicks
        }
    }

    /** 刀を納める */
    private inner class Sheathe : BossSkill {
        override val id: String get() = this@AlphaOugiSkill.id
        private var tick = 0
        override fun canStart(boss: Boss) = true
        override fun start(boss: Boss) {
            tick = 0
            boss.playOnce(settings.sheatheAnimation)
        }

        override fun tick(boss: Boss): Boolean {
            Facing.faceTarget(boss, alpha.focusTarget)
            if (tick == settings.hideTick) {
                alpha.setSheathed(true)
                AlphaFx.sheathe(boss.entity.location)
            }
            tick++
            return tick >= settings.sheatheTicks
        }
    }

    /** 居合の一閃（振り始めてから draw-tick で抜く。振る前の急接近の間は納めたまま） */
    private inner class Draw : BossSkill {
        override val id: String get() = finale.id
        override val soundTick: Int? get() = finale.soundTick
        override fun canStart(boss: Boss) = true
        override fun start(boss: Boss) {
            finale.start(boss)
        }

        override fun tick(boss: Boss): Boolean {
            if (finale.soundTick == settings.drawTick && alpha.isSheathed) {
                alpha.setSheathed(false)
                AlphaFx.draw(boss.entity.location)
            }
            return finale.tick(boss)
        }

        override fun stop(boss: Boss) {
            finale.stop(boss)
            alpha.setSheathed(false)
        }
    }
}
