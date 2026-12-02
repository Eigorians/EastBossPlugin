package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaBoss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaFx
import com.eastcompany.eastsub.eastBossPlugin.config.ConfigSection
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.common.BoneStrikeSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Facing
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.entity.EntityDamageByEntityEvent

/**
 * アルファの一振り（[BoneStrikeSkill] に、合図・赤い技・学習・残像を足したもの）。
 *
 * - 合図: 判定区間が始まる cue-lead-ticks 前に、刃が光って音が鳴る（白 = ジャストガードできる）。光は判定区間の終わりまで残る
 * - perilous: true の技は赤く光り、ジャストガードもふつうのガードも効かない（判定の間、近くの相手の盾を下ろさせる）
 * - 学習: 始めたときに主な標的を覚え、当たる・ガード・ジャストガード・何も起きない（かわされた）を数える（[AlphaBoss.learning]）
 * - 本気: echo-delay-ticks が 0 より大きい技は、振り始めた所に残像が残り、その tick 遅れて同じ振りが扇の範囲に当たる
 * - afterimages: true なら、振る前の急接近（approach-*）の間に残像を残す
 */
class AlphaStrikeSkill(
    override val id: String,
    private val settings: Settings,
    private val alpha: AlphaBoss,
    /** 学習に数えるか（返し斬りなど、相手の出方で決まる技は数えない） */
    private val learnable: Boolean = true,
) : BossSkill {

    data class Settings(
        val strike: BoneStrikeSkill.Settings,
        val cueLead: Int,
        val perilous: Boolean,
        val echoDelay: Int,
        val echoRadius: Double,
        val echoDegrees: Double,
        val echoDamage: Double,
        val afterimages: Boolean,
        val knockback: Double,
    ) {
        companion object {
            fun load(section: ConfigSection): Settings = Settings(
                strike = BoneStrikeSkill.Settings.load(section),
                cueLead = section.int(Names.SkillConfig.CUE_LEAD_TICKS, 5).coerceAtLeast(1),
                perilous = section.boolean(Names.SkillConfig.PERILOUS, false),
                echoDelay = section.int(Names.SkillConfig.ECHO_DELAY_TICKS, 0),
                echoRadius = section.double(Names.SkillConfig.ECHO_RADIUS, 3.2),
                echoDegrees = section.double(Names.SkillConfig.ECHO_DEGREES, 140.0),
                echoDamage = section.double(Names.SkillConfig.ECHO_DAMAGE, 3.0),
                afterimages = section.boolean(Names.SkillConfig.AFTERIMAGES, false),
                knockback = section.double(Names.SkillConfig.KNOCKBACK, 0.3),
            )
        }
    }

    /** 判定区間 */
    val hitWindows: List<IntRange> get() = settings.strike.hitWindows
    val animation: String get() = settings.strike.animation
    val range: Double get() = settings.strike.range
    val isPerilous: Boolean get() = settings.perilous

    private val inner = BoneStrikeSkill(id, settings.strike, emptyList(),
        pickTarget = { _, range -> alpha.pickTarget(range) }) { boss, victim -> knock(boss, victim) }

    override val weight: Int get() = settings.strike.weight
    override val soundTick: Int? get() = inner.soundTick

    private var lastTick = Int.MIN_VALUE
    private var approachTicks = 0
    private var origin: Location? = null
    private var echoed = false

    override fun canStart(boss: Boss): Boolean = inner.canStart(boss)

    override fun start(boss: Boss) {
        lastTick = Int.MIN_VALUE
        approachTicks = 0
        origin = null
        echoed = false
        val target = alpha.pickTarget(range)
        if (learnable) alpha.beginMove(id, target)
        inner.start(boss)
    }

    override fun tick(boss: Boss): Boolean {
        val t = inner.soundTick ?: 0
        if (t < 0) {
            // 振る前の急接近
            approachTicks++
            if (settings.afterimages && approachTicks % 2 == 0) alpha.dashAfterimage()
            AlphaFx.dashTrail(boss.entity.location)
        } else if (t != lastTick) {
            lastTick = t
            onStrikeTick(boss, t)
        }
        val inWindow = t >= 0 && hitWindows.any { t in (it.first - 1)..it.last }
        if (settings.perilous && inWindow) {
            lowerShields(boss)
            var done = false
            boss.unblockable(boss.entity) { done = inner.tick(boss) }
            return done
        }
        return inner.tick(boss)
    }

    override fun stop(boss: Boss) {
        inner.stop(boss)
        alpha.edgeGlow(false, settings.perilous)
        if (learnable) alpha.endMove(id)
    }

    override fun modifyIncomingDamage(boss: Boss, event: EntityDamageByEntityEvent) {
        inner.modifyIncomingDamage(boss, event)
    }

    /** 振り始めてからの tick ごとの合図・音・残像 */
    private fun onStrikeTick(boss: Boss, t: Int) {
        if (t == 0) origin = boss.entity.location.clone()
        for (w in hitWindows) {
            val cueAt = (w.first - settings.cueLead).coerceAtLeast(0)
            if (t == cueAt) {
                alpha.edgeGlow(true, settings.perilous)
                AlphaFx.cue(alpha.bladeTip() ?: boss.entity.location.add(0.0, 1.4, 0.0), settings.perilous)
            }
            if (t == w.first) AlphaFx.swing(boss.entity, settings.perilous)
            if (t in w) alpha.bladeTip()?.let { AlphaFx.trail(it, settings.perilous) }
            if (t == w.last + 1) alpha.edgeGlow(false, settings.perilous)
        }
        if (settings.echoDelay > 0 && !echoed && alpha.isRaging && t == settings.echoDelay) {
            echoed = true
            val at = origin ?: boss.entity.location
            alpha.spawnEcho(at, animation, hitWindows.firstOrNull() ?: (0..0), settings.echoRadius, settings.echoDegrees, settings.echoDamage, id, settings.strike.animationSpeed)
        }
    }

    /** 赤い技: 判定の間、届く所で盾を構えている相手の盾を下ろさせる */
    private fun lowerShields(boss: Boss) {
        val r = range + 3.0
        for (p in boss.entity.location.getNearbyPlayers(r)) {
            if (p.isHandRaised && p.activeItem.type == Material.SHIELD) p.clearActiveItem()
        }
    }

    private fun knock(boss: Boss, victim: LivingEntity) {
        val away = victim.location.toVector().subtract(boss.entity.location.toVector()).setY(0)
        if (away.lengthSquared() < 1e-4) away.copy(Facing.forward(boss.entity))
        victim.velocity = away.normalize().multiply(settings.knockback).setY(0.18)
        if (victim is Player) victim.world.spawnParticle(org.bukkit.Particle.CRIT, victim.location.add(0.0, victim.height * 0.6, 0.0), 8, 0.2, 0.3, 0.2, 0.2)
    }
}
