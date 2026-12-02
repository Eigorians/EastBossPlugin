package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha

import com.eastcompany.eastsub.eastBossPlugin.skill.util.TargetFinder
import org.bukkit.Location
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.util.Vector
import java.util.UUID
import kotlin.math.abs

/**
 * 飛ぶ斬撃（三日月の弧が地面と平行に飛ぶ）。技が終わっても飛び続けるので、ボスが毎tick進める。
 *
 * 高さの帯（放った所の地面からの高さ）に体が重なった相手に当たる:
 *   low  … 地面すれすれ（0 〜 low-top）。跳んで飛び越える
 *   high … 頭の高さ（high-bottom 〜 high-top）。しゃがむとくぐれる（しゃがんだ背の高さ 1.5 より上を通る）
 * ブロックに当たると消える。ジャストガードもできる（ダメージを消すだけ。弾き返しはしない）。
 */
class AlphaWaves(private val boss: AlphaBoss) {

    data class Spec(
        val speed: Double,
        val range: Double,
        val halfWidth: Double,
        val bottom: Double,
        val top: Double,
        val damage: Double,
        val high: Boolean,
        val moveId: String,
    )

    private class Wave(
        var pos: Location,
        val forward: Vector,
        val side: Vector,
        val baseY: Double,
        val spec: Spec,
        val owner: Any,
    ) {
        var traveled = 0.0
        val hit = HashSet<UUID>()
    }

    private val waves = mutableListOf<Wave>()

    /** owner（放った技）の斬撃がまだ飛んでいるか */
    fun isFlying(owner: Any): Boolean = waves.any { it.owner === owner }

    /** from（地面の高さ）から forward へ放つ */
    fun fire(from: Location, forward: Vector, spec: Spec, owner: Any) {
        val f = forward.clone().setY(0)
        if (f.lengthSquared() < 1e-6) return
        f.normalize()
        val side = Vector(-f.z, 0.0, f.x)
        waves += Wave(from.clone(), f, side, from.y, spec, owner)
        AlphaFx.waveRelease(from, spec.high)
    }

    fun tick() {
        val it = waves.iterator()
        while (it.hasNext()) {
            val w = it.next()
            if (!advance(w)) it.remove()
        }
    }

    fun clear() = waves.clear()

    /** 1tick 進める。消えたら false */
    private fun advance(w: Wave): Boolean {
        val s = w.spec
        w.pos = w.pos.clone().add(w.forward.clone().multiply(s.speed))
        w.traveled += s.speed
        if (w.traveled > s.range) return false
        val midY = w.baseY + (s.bottom + s.top) / 2
        val center = Location(w.pos.world, w.pos.x, midY, w.pos.z)
        if (!center.block.isPassable) return false
        AlphaFx.wave(center, w.side, w.forward, s.halfWidth, s.high)
        // 当たり判定: 弧の幅（横）と、進んだぶんの奥行き、高さの帯
        val reach = s.halfWidth + 1.0
        for (e in center.world.getNearbyEntities(center, reach, 3.0, reach)) {
            if (e !is LivingEntity || e.uniqueId in w.hit || !TargetFinder.isValidTarget(boss, e)) continue
            val rel = e.location.toVector().subtract(w.pos.toVector())
            val along = rel.dot(w.forward)
            val across = rel.dot(w.side)
            if (along < -s.speed - 0.4 || along > 0.6) continue
            if (abs(across) > s.halfWidth + e.width / 2) continue
            val feet = e.location.y - w.baseY
            val head = feet + e.height
            if (head < s.bottom || feet > s.top) continue
            w.hit += e.uniqueId
            boss.strike(e, s.damage, s.moveId, perilous = false)
            if (e is Player && boss.status.justGuard.guardedNow(e)) continue
            e.velocity = w.forward.clone().multiply(0.45).setY(if (s.high) 0.15 else 0.35)
        }
        return true
    }
}
