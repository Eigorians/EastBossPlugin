package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha

import com.eastcompany.eastsub.eastBossPlugin.skill.util.Facing
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Ground
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Reflect
import com.eastcompany.eastsub.eastBossPlugin.skill.util.TargetFinder
import kr.toxicity.model.api.animation.AnimationIterator
import kr.toxicity.model.api.animation.AnimationModifier
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter
import kr.toxicity.model.api.tracker.DummyTracker
import kr.toxicity.model.api.tracker.ModelScaler
import org.bukkit.Location
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.util.Vector
import java.util.UUID

/**
 * 投げた刀（モデル alpha_katana を DummyTracker で置く）。ブーメランのように回って飛び、戻ってくる。
 *
 *   OUT     … まっすぐ飛ぶ（標的を overshoot ブロック越えるか、maxDistance まで。ブロックに当たったら折り返す）
 *   BACK    … アルファの手元へ向かって戻る（ブロックはすり抜ける）。着いたらつかむ（[AlphaBoss.onKatanaCaught]）
 *   FALLING … ジャストガードで弾かれた: くるくる回りながら弧を描いて落ちる
 *   STUCK   … 地面に刺さった（拾われるまで残る。[AlphaBoss.onKatanaStuck]）
 *
 * 行きと帰りで1回ずつ、通り道の相手に当たる。近くまで来た瞬間にジャストガードすると弾ける（skill.util.Reflect）。
 */
class AlphaKatana private constructor(
    private val boss: AlphaBoss,
    private val tracker: DummyTracker,
    start: Location,
    private var dir: Vector,
    private val spec: Spec,
    private val target: LivingEntity?,
) {

    /** 飛び方・当たり方（剣投げの技の yml から） */
    data class Spec(
        val speed: Double,
        val returnSpeed: Double,
        val maxDistance: Double,
        val overshoot: Double,
        val hitRadius: Double,
        val reflectRadius: Double,
        val damage: Double,
        val moveId: String,
    )

    enum class State { OUT, BACK, FALLING, STUCK, GONE }

    var state = State.OUT
        private set

    /** 今の位置（刀の真ん中） */
    var position: Location = start.clone()
        private set

    private var traveled = 0.0
    private var age = 0
    private val hitOut = HashSet<UUID>()
    private val hitBack = HashSet<UUID>()
    private var fallVel = Vector()

    /** 刺さった所（地面。拾いに行く場所） */
    var stuckAt: Location? = null
        private set

    private val outLimit: Double = run {
        val t = target?.location
        val toTarget = t?.let { Math.hypot(it.x - start.x, it.z - start.z) } ?: spec.maxDistance
        (toTarget + spec.overshoot).coerceIn(3.0, spec.maxDistance)
    }

    fun tick() {
        if (state == State.GONE || tracker.isClosed) return
        age++
        show()
        when (state) {
            State.OUT -> flyOut()
            State.BACK -> flyBack()
            State.FALLING -> fall()
            State.STUCK -> if (age % 20 == 0) AlphaFx.katanaTrail(position.clone().add(0.0, 0.6, 0.0))
            State.GONE -> {}
        }
    }

    private fun flyOut() {
        val step = dir.clone().multiply(spec.speed)
        val next = position.clone().add(step)
        if (!next.block.isPassable) {
            state = State.BACK
            return
        }
        moveTo(next)
        traveled += spec.speed
        if (age % 3 == 0) AlphaFx.katanaWhirl(position)
        AlphaFx.katanaTrail(position)
        if (checkReflect()) return
        hitAround(hitOut)
        if (traveled >= outLimit || age > MAX_OUT_TICKS) state = State.BACK
    }

    private fun flyBack() {
        val hand = boss.entity.location.add(0.0, boss.entity.height * 0.62, 0.0)
        val v = hand.toVector().subtract(position.toVector())
        val d = v.length()
        if (d <= spec.returnSpeed + 0.6 || age > MAX_TOTAL_TICKS) {
            state = State.GONE
            close()
            boss.onKatanaCaught()
            return
        }
        dir = v.multiply(1 / d)
        moveTo(position.clone().add(dir.clone().multiply(spec.returnSpeed)))
        if (age % 3 == 0) AlphaFx.katanaWhirl(position)
        AlphaFx.katanaTrail(position)
        if (checkReflect()) return
        hitAround(hitBack)
    }

    /** 弾かれて落ちていく（回りながら弧を描く） */
    private fun fall() {
        fallVel.y -= GRAVITY
        val next = position.clone().add(fallVel)
        val ground = Ground.groundY(next.world, next.x, next.y + 0.5, next.z, 8)
        if (!next.block.isPassable || next.y <= ground + 0.1 || age > MAX_TOTAL_TICKS) {
            stick(Location(next.world, next.x, ground, next.z))
            return
        }
        moveTo(next)
        AlphaFx.katanaTrail(position)
    }

    /** ジャストガードで弾かれたか（弾かれたら落ち始める） */
    private fun checkReflect(): Boolean {
        val by = Reflect.tryReflect(boss, position, spec.reflectRadius) ?: return false
        // 弾いた人からアルファの方へ、上へ跳ね上げる
        val away = boss.entity.location.toVector().subtract(by.location.toVector()).setY(0)
        val flat = if (away.lengthSquared() > 1e-4) away.normalize() else dir.clone().setY(0).normalize().multiply(-1)
        fallVel = flat.multiply(0.32).setY(0.62)
        state = State.FALLING
        tracker.animate(SPIN, AnimationModifier.builder().type(AnimationIterator.Type.LOOP).speed(0.6f).start(1).build())
        boss.onKatanaReflected(by)
        return true
    }

    private fun stick(ground: Location) {
        state = State.STUCK
        val yaw = Facing.yawOf(fallVel.clone().setY(0).let { if (it.lengthSquared() < 1e-6) Vector(0, 0, 1) else it })
        val at = ground.clone().add(0.0, STUCK_CENTER_OFFSET, 0.0)
        at.yaw = yaw
        at.pitch = 0f
        position = at
        tracker.location(BukkitAdapter.adapt(at))
        tracker.stopAnimation(SPIN)
        tracker.animate(STUCK, AnimationModifier.DEFAULT_WITH_PLAY_ONCE)
        stuckAt = ground.clone()
        AlphaFx.katanaStuck(ground)
        boss.onKatanaStuck(ground)
    }

    private fun hitAround(hit: MutableSet<UUID>) {
        val r = spec.hitRadius
        for (e in position.world.getNearbyEntities(position, r + 1.0, r + 1.5, r + 1.0)) {
            if (e !is LivingEntity || e.uniqueId in hit || !TargetFinder.isValidTarget(boss, e)) continue
            // 体の箱と刀の距離
            val box = e.boundingBox
            val cx = position.x.coerceIn(box.minX, box.maxX)
            val cy = position.y.coerceIn(box.minY, box.maxY)
            val cz = position.z.coerceIn(box.minZ, box.maxZ)
            val dx = position.x - cx
            val dy = position.y - cy
            val dz = position.z - cz
            if (dx * dx + dy * dy + dz * dz > r * r) continue
            hit += e.uniqueId
            boss.strike(e, spec.damage, spec.moveId, perilous = false)
            if (e is Player && boss.status.justGuard.guardedNow(e)) continue
            e.velocity = dir.clone().setY(0).multiply(0.4).setY(0.2)
        }
    }

    private fun moveTo(loc: Location) {
        val l = loc.clone()
        l.yaw = Facing.yawOf(dir.clone().setY(0).let { if (it.lengthSquared() < 1e-6) Vector(0, 0, 1) else it })
        l.pitch = 0f
        position = l
        tracker.location(BukkitAdapter.adapt(l))
    }

    private fun show() {
        for (p in position.world.getNearbyPlayers(position, VIEW_RANGE)) {
            val pp = BukkitAdapter.adapt(p)
            if (!tracker.isSpawned(pp)) tracker.spawn(pp)
        }
    }

    /** 消す（拾われた・つかまれた・ボスが消えた） */
    fun close() {
        state = State.GONE
        if (!tracker.isClosed) tracker.close()
    }

    companion object {
        private const val VIEW_RANGE = 64.0
        private const val GRAVITY = 0.07
        private const val MAX_OUT_TICKS = 40
        private const val MAX_TOTAL_TICKS = 120
        /** 刺さったとき、刀の真ん中を地面からどれだけの高さに置くか（切っ先が深く刺さり、柄が地面の少し上に来る） */
        private const val STUCK_CENTER_OFFSET = -0.25
        const val SPIN = "spin"
        const val STUCK = "stuck"

        /** 投げる。モデルが無ければ null */
        fun launch(boss: AlphaBoss, model: String, from: Location, dir: Vector, spec: Spec, target: LivingEntity?): AlphaKatana? {
            val renderer = boss.plugin.betterModel.model(model) ?: return null
            val start = from.clone().also { it.pitch = 0f }
            val tracker = renderer.create(BukkitAdapter.adapt(start))
            tracker.scaler(ModelScaler.value(boss.settings.modelScale.toFloat()))
            tracker.animate(SPIN, AnimationModifier.builder().type(AnimationIterator.Type.LOOP).start(1).build())
            val d = dir.clone().let { if (it.lengthSquared() < 1e-6) Facing.forward(boss.entity) else it.normalize() }
            return AlphaKatana(boss, tracker, start, d, spec, target).also { it.show() }
        }
    }
}
