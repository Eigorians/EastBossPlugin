package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha

import kr.toxicity.model.api.animation.AnimationIterator
import kr.toxicity.model.api.animation.AnimationModifier
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter
import kr.toxicity.model.api.tracker.DummyTracker
import kr.toxicity.model.api.tracker.ModelScaler
import kr.toxicity.model.api.tracker.TrackerUpdateAction
import kr.toxicity.model.api.util.function.BonePredicate
import org.bukkit.Location

/**
 * アルファの残像。本体と同じモデルを、エンティティなしで置いたもの（BetterModel の DummyTracker）。
 * 色を付けて（tint）その場に残し、life tick で消える。急接近の軌跡や、本気の「一拍遅れた斬り」に使う。
 *
 * 作るのは [AlphaBoss.spawnAfterimage]（ボスが消えるときもまとめて消える）。
 */
class AlphaAfterimage private constructor(
    private val tracker: DummyTracker,
    val location: Location,
    private var life: Int,
) {

    val isClosed: Boolean get() = tracker.isClosed

    /** 毎tick呼ぶ。寿命が尽きたら消して false */
    fun tick(): Boolean {
        if (tracker.isClosed) return false
        for (p in location.world.getNearbyPlayers(location, VIEW_RANGE)) {
            val pp = BukkitAdapter.adapt(p)
            if (!tracker.isSpawned(pp)) tracker.spawn(pp)
        }
        if (--life <= 0) {
            close()
            return false
        }
        return true
    }

    fun close() {
        if (!tracker.isClosed) tracker.close()
    }

    companion object {
        private const val VIEW_RANGE = 64.0

        /**
         * 残像を作る。モデルが無ければ null。
         * @param animation 流すアニメ（loop なら繰り返す）
         * @param parts 表示・非表示にするボーン（タグを除いた名前 → 見せるか）
         */
        fun create(
            boss: AlphaBoss,
            at: Location,
            animation: String,
            loop: Boolean,
            life: Int,
            tint: Int,
            parts: Map<String, Boolean>,
            speed: Float = 1f,
        ): AlphaAfterimage? {
            val renderer = boss.plugin.betterModel.model(boss.settings.model) ?: return null
            val start = at.clone().also { it.pitch = 0f }
            val tracker = renderer.create(BukkitAdapter.adapt(start))
            tracker.scaler(ModelScaler.value(boss.settings.modelScale.toFloat()))
            tracker.update(TrackerUpdateAction.tint(tint), BonePredicate.name(AlphaBoss.ROOT_BONE).withChildren())
            for ((name, visible) in parts) {
                tracker.update(TrackerUpdateAction.togglePart(visible), BonePredicate.name(name).withChildren())
            }
            if (animation.isNotEmpty()) {
                val type = if (loop) AnimationIterator.Type.LOOP else AnimationIterator.Type.PLAY_ONCE
                // 本体と同じく、1回だけ流す動きは頭を削ってあるので、同じ長さかけて移る（刃の当たる瞬間を本体と揃える）
                val start = if (loop) 1 else AlphaBoss.BLEND_TICKS
                tracker.animate(animation, AnimationModifier.builder().type(type).speed(speed).start(start).build())
            }
            return AlphaAfterimage(tracker, start, life).also { it.tick() }
        }
    }
}
