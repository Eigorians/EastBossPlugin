package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaBoss
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.AlphaFx
import com.eastcompany.eastsub.eastBossPlugin.config.ConfigSection
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Facing
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Ground
import org.bukkit.Location
import org.bukkit.util.Vector

/**
 * 地面に刺さった刀を拾いに行く（素手の間だけ）。
 * 刀のそばまで駆け寄り（run-animation・run-speed）、しゃがんで引き抜く（pickup-animation。pickup-tick で刀を手に戻す）。
 * 駆け寄れなければ max-ticks で刀のそばへ跳ぶ。素手の間が長いほど選ばれやすい（[AlphaBoss.retrieveWeight]）。
 */
class AlphaRetrieveSkill(
    override val id: String,
    private val settings: Settings,
    private val alpha: AlphaBoss,
) : BossSkill {

    data class Settings(
        val runAnimation: String,
        val runSpeed: Double,
        val maxTicks: Int,
        val pickupAnimation: String,
        val pickupTick: Int,
        val pickupTicks: Int,
    ) {
        companion object {
            fun load(section: ConfigSection): Settings = Settings(
                runAnimation = section.string(Names.SkillConfig.RUN_ANIMATION, "run"),
                runSpeed = section.double(Names.SkillConfig.RUN_SPEED, 0.55).coerceAtLeast(0.1),
                maxTicks = section.int(Names.SkillConfig.MAX_TICKS, 50),
                pickupAnimation = section.string(Names.SkillConfig.PICKUP_ANIMATION, "pickup"),
                pickupTick = section.int(Names.SkillConfig.PICKUP_TICK, 6),
                pickupTicks = section.int(Names.SkillConfig.PICKUP_TICKS, 16),
            )
        }
    }

    override val weight: Int get() = alpha.retrieveWeight()

    private var running = true
    private var tick = 0

    override fun canStart(boss: Boss): Boolean = alpha.isDisarmed && alpha.stuckKatanaAt != null

    override fun start(boss: Boss) {
        running = true
        tick = 0
        boss.playLoop(settings.runAnimation, lerpTicks = 2)
        AlphaFx.dashStart(boss.entity.location)
    }

    override fun tick(boss: Boss): Boolean {
        val at = alpha.stuckKatanaAt ?: return true
        if (running) {
            val e = boss.entity
            val from = e.location
            val to = Vector(at.x - from.x, 0.0, at.z - from.z)
            val dist = to.length()
            if (dist <= STOP_DISTANCE || tick >= settings.maxTicks) {
                if (dist > STOP_DISTANCE + 0.5) jumpTo(boss, at)
                running = false
                tick = 0
                boss.stopAnimation(settings.runAnimation)
                // 刀が体の正面・1 ブロック先に来る向き
                Facing.face(e, Vector(at.x - e.location.x, 0.0, at.z - e.location.z))
                boss.playOnce(settings.pickupAnimation)
                return false
            }
            val dir = to.multiply(1 / dist)
            val next = Ground.step(from.clone().add(dir.clone().multiply(minOf(settings.runSpeed, dist - STOP_DISTANCE + 0.1))))
            if (next != null) {
                next.direction = dir
                next.pitch = 0f
                e.teleport(next)
                if (tick % 3 == 0) AlphaFx.stepDust(from)
            }
            tick++
            return false
        }
        if (tick == settings.pickupTick) alpha.pickUpKatana()
        tick++
        return tick >= settings.pickupTicks
    }

    override fun stop(boss: Boss) {
        boss.stopAnimation(settings.runAnimation)
        // 途中で止められても、拾う前なら素手のまま（もう一度拾いに行く）
    }

    /** 刀のそばへ跳ぶ（たどり着けないとき） */
    private fun jumpTo(boss: Boss, at: Location) {
        val e = boss.entity
        val back = Vector(e.location.x - at.x, 0.0, e.location.z - at.z)
        val off = if (back.lengthSquared() > 1e-4) back.normalize().multiply(STOP_DISTANCE) else Vector(0.0, 0.0, STOP_DISTANCE)
        val dest = at.clone().add(off)
        dest.y = Ground.groundY(dest.world, dest.x, dest.y + 2.0, dest.z, 6)
        dest.yaw = e.location.yaw
        dest.pitch = 0f
        AlphaFx.dashStart(e.location)
        e.teleport(dest)
        AlphaFx.dashStart(dest)
    }

    private companion object {
        /** 刀からこの距離（ブロック）で止まって拾う */
        const val STOP_DISTANCE = 1.0
    }
}
