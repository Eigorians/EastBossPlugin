package com.eastcompany.eastsub.eastBossPlugin.boss

import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.entity.Mob
import org.bukkit.util.BoundingBox
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * ブロックに埋まったボスを、近くの空いている所へワープさせる（ブロックは壊さない）。
 * 召喚地点を前もってブロックで埋めておき、動けない・見えないボスを一方的に削るのを防ぐ。
 * 召喚の直後（BossManager.spawn）と、技の合間（Boss.tick）に調べる
 */
object Unbury {

    /** 行き先を探す回数（だんだん遠くまで探す） */
    private const val TRIES = 48
    /** 行き先を探す距離（ブロック） */
    private const val MIN_RADIUS = 2.0
    private const val MAX_RADIUS = 12.0
    /** 行き先の足元を、元の高さから上下に探す段数 */
    private const val VERTICAL_SEARCH = 6
    /** 近くに空きが無いとき、真上（積まれたブロックの上）を探す段数 */
    private const val UPWARD_SEARCH = 32
    /** 地面に立っているだけで「埋まっている」とみなさないよう、当たり判定の箱を少し縮める */
    private const val INSET = 0.05

    /** 体（当たり判定の箱）がブロックに重なっているか */
    fun isBuried(mob: Mob): Boolean = mob.world.hasCollisionsIn(mob.boundingBox.clone().expand(-INSET))

    /**
     * 埋まっていたら、近くの空いている所へワープする。
     * @return ワープしたら true（埋まっていない・行き先が無ければ false）
     */
    fun escape(mob: Mob): Boolean {
        if (!isBuried(mob)) return false
        val from = mob.location
        val to = findFreeSpot(mob, from) ?: return false
        playEffect(mob, from)
        mob.teleport(to)
        playEffect(mob, to)
        return true
    }

    /** 体がすっぽり収まり、足元に地面がある所。近くからランダムに探し、無ければ真上 */
    private fun findFreeSpot(mob: Mob, center: Location): Location? {
        for (i in 0 until TRIES) {
            val radius = MIN_RADIUS + (MAX_RADIUS - MIN_RADIUS) * (i + 1) / TRIES
            val angle = Random.nextDouble(Math.PI * 2)
            val x = center.x + cos(angle) * radius
            val z = center.z + sin(angle) * radius
            val y = standY(mob, x, center.y, z) ?: continue
            return Location(center.world, x, y, z, center.yaw, center.pitch)
        }
        val base = floor(center.y).toInt()
        for (dy in 1..UPWARD_SEARCH) {
            val y = (base + dy).toDouble()
            if (fits(mob, center.x, y, center.z)) return Location(center.world, center.x, y, center.z, center.yaw, center.pitch)
        }
        return null
    }

    /** (x, z) で立てる高さ。元の高さに近い順（0, +1, -1, +2, -2 …）に探す */
    private fun standY(mob: Mob, x: Double, baseY: Double, z: Double): Double? {
        val base = floor(baseY).toInt()
        for (step in 0..VERTICAL_SEARCH * 2) {
            val dy = if (step % 2 == 1) (step + 1) / 2 else -(step / 2)
            val y = (base + dy).toDouble()
            if (fits(mob, x, y, z)) return y
        }
        return null
    }

    /** 足元を (x, y, z) にしたとき、体がブロックに重ならず、足元に地面があり、液体の中でないか */
    private fun fits(mob: Mob, x: Double, y: Double, z: Double): Boolean {
        val box = mob.boundingBox
        val here = mob.location
        val moved = box.clone().shift(x - here.x, y - box.minY, z - here.z).expand(-INSET)
        val world = mob.world
        if (world.hasCollisionsIn(moved)) return false
        val below = BoundingBox(moved.minX, y - 0.2, moved.minZ, moved.maxX, y - 0.01, moved.maxZ)
        if (!world.hasCollisionsIn(below)) return false
        return !world.getBlockAt(floor(x).toInt(), floor(y).toInt(), floor(z).toInt()).isLiquid
    }

    private fun playEffect(mob: Mob, at: Location) {
        val height = mob.height
        val width = mob.width
        val middle = at.clone().add(0.0, height * 0.5, 0.0)
        at.world.spawnParticle(Particle.PORTAL, middle, 60, width * 0.5, height * 0.4, width * 0.5, 0.4)
        at.world.spawnParticle(Particle.LARGE_SMOKE, middle, 20, width * 0.4, height * 0.3, width * 0.4, 0.02)
        at.world.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, SoundCategory.HOSTILE, 1.2f, 0.6f)
    }
}
