package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha

import org.bukkit.Color
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.util.Vector
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** アルファの見た目の演出（パーティクル）と効果音。言葉は使わず、光と音だけで伝える */
object AlphaFx {

    val WHITE = Particle.DustOptions(Color.fromRGB(236, 248, 255), 1.1f)
    val WHITE_BIG = Particle.DustOptions(Color.fromRGB(236, 248, 255), 1.8f)
    val SKY = Particle.DustOptions(Color.fromRGB(150, 214, 240), 1.0f)
    val PINK = Particle.DustOptions(Color.fromRGB(255, 182, 206), 1.0f)
    val RED = Particle.DustOptions(Color.fromRGB(255, 46, 64), 1.3f)
    val RED_BIG = Particle.DustOptions(Color.fromRGB(255, 46, 64), 2.0f)
    val GOLD = Particle.DustOptions(Color.fromRGB(255, 214, 120), 1.0f)

    // ===== 合図 =====

    /** 振る直前の合図: 刃が光る（白 = ジャストガードできる / 赤 = できない。避ける） */
    fun cue(at: Location, red: Boolean) {
        val w = at.world
        if (red) {
            w.spawnParticle(Particle.DUST, at, 24, 0.25, 0.25, 0.25, 0.0, RED_BIG)
            w.spawnParticle(Particle.DUST, at, 10, 0.6, 0.6, 0.6, 0.0, RED)
            w.playSound(at, Sound.BLOCK_BELL_USE, SoundCategory.HOSTILE, 1.4f, 0.55f)
            w.playSound(at, Sound.ENTITY_WARDEN_HEARTBEAT, SoundCategory.HOSTILE, 1.6f, 1.4f)
        } else {
            w.spawnParticle(Particle.END_ROD, at, 6, 0.05, 0.05, 0.05, 0.02)
            w.spawnParticle(Particle.DUST, at, 10, 0.12, 0.12, 0.12, 0.0, WHITE_BIG)
            w.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.HOSTILE, 1.6f, 1.9f)
            w.playSound(at, Sound.ITEM_TRIDENT_HIT_GROUND, SoundCategory.HOSTILE, 0.9f, 2.0f)
        }
    }

    /** 振っている刃の軌跡（判定の間） */
    fun trail(at: Location, red: Boolean) {
        at.world.spawnParticle(Particle.DUST, at, 2, 0.05, 0.05, 0.05, 0.0, if (red) RED else WHITE)
    }

    /** 振るときの風切り音 */
    fun swing(entity: Entity, heavy: Boolean) {
        val at = entity.location
        at.world.playSound(at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.HOSTILE, 1.3f, if (heavy) 0.7f else 1.25f)
        at.world.playSound(at, Sound.ITEM_TRIDENT_THROW, SoundCategory.HOSTILE, 0.8f, if (heavy) 0.8f else 1.5f)
    }

    // ===== 弾く・反撃の間・崩し =====

    /** 攻撃を弾いた（金属の澄んだ音と火花） */
    fun deflect(at: Location) {
        val w = at.world
        w.spawnParticle(Particle.CRIT, at, 10, 0.15, 0.15, 0.15, 0.35)
        w.spawnParticle(Particle.ELECTRIC_SPARK, at, 6, 0.1, 0.1, 0.1, 0.08)
        w.spawnParticle(Particle.DUST, at, 4, 0.1, 0.1, 0.1, 0.0, WHITE)
        w.playSound(at, Sound.ITEM_SHIELD_BLOCK, SoundCategory.HOSTILE, 1.0f, 1.7f)
        w.playSound(at, Sound.BLOCK_ANVIL_LAND, SoundCategory.HOSTILE, 0.22f, 2.0f)
    }

    /** ジャストガードした人にだけ: 反撃の間が開いた（ボスのまわりに光の粒・高い鈴の音） */
    fun counterOpen(player: Player, at: Location) {
        player.spawnParticle(Particle.DUST, at, 18, 0.45, 0.6, 0.45, 0.0, GOLD)
        player.spawnParticle(Particle.ENCHANTED_HIT, at, 14, 0.35, 0.5, 0.35, 0.2)
        player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_BELL, SoundCategory.HOSTILE, 1.0f, 1.6f)
    }

    /** 反撃の間が続いている（その人にだけ、ボスに小さな光） */
    fun counterGlint(player: Player, at: Location) {
        player.spawnParticle(Particle.DUST, at, 2, 0.35, 0.5, 0.35, 0.0, GOLD)
    }

    /** 反撃が通った */
    fun counterHit(at: Location) {
        val w = at.world
        w.spawnParticle(Particle.CRIT, at, 16, 0.25, 0.35, 0.25, 0.4)
        w.spawnParticle(Particle.DUST, at, 8, 0.2, 0.3, 0.2, 0.0, GOLD)
        w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 1.1f, 0.9f)
    }

    /** 崩れた: 刀が弾かれ、白い光が割れる */
    fun postureBreak(at: Location) {
        val w = at.world
        w.spawnParticle(Particle.DUST, at, 40, 0.5, 0.6, 0.5, 0.0, WHITE_BIG)
        w.spawnParticle(Particle.CRIT, at, 30, 0.4, 0.5, 0.4, 0.5)
        w.spawnParticle(Particle.CHERRY_LEAVES, at, 24, 0.6, 0.6, 0.6, 0.0)
        w.playSound(at, Sound.ITEM_SHIELD_BREAK, SoundCategory.HOSTILE, 1.4f, 0.8f)
        w.playSound(at, Sound.BLOCK_ANVIL_LAND, SoundCategory.HOSTILE, 0.7f, 0.6f)
        w.playSound(at, Sound.BLOCK_BELL_RESONATE, SoundCategory.HOSTILE, 1.2f, 1.4f)
    }

    // ===== 見抜き =====

    /** 癖を見抜いた: 目から流れる赤い光、低い金属音 */
    fun read(at: Location) {
        val w = at.world
        w.spawnParticle(Particle.DUST, at, 10, 0.25, 0.08, 0.25, 0.0, RED)
        w.playSound(at, Sound.BLOCK_ANVIL_LAND, SoundCategory.HOSTILE, 0.5f, 0.5f)
        w.playSound(at, Sound.ITEM_TRIDENT_RETURN, SoundCategory.HOSTILE, 1.4f, 0.5f)
    }

    // ===== 動き =====

    fun stepDust(at: Location) {
        at.world.spawnParticle(Particle.CLOUD, at.clone().add(0.0, 0.1, 0.0), 2, 0.15, 0.02, 0.15, 0.005)
    }

    fun step(entity: Entity) {
        val at = entity.location
        at.world.playSound(at, Sound.BLOCK_WOOL_STEP, SoundCategory.HOSTILE, 0.8f, 1.5f)
    }

    /** 急接近の踏み切り */
    fun dashStart(at: Location) {
        val w = at.world
        w.spawnParticle(Particle.CLOUD, at.clone().add(0.0, 0.1, 0.0), 8, 0.3, 0.05, 0.3, 0.04)
        w.spawnParticle(Particle.CHERRY_LEAVES, at.clone().add(0.0, 1.0, 0.0), 8, 0.4, 0.5, 0.4, 0.0)
        w.playSound(at, Sound.ITEM_TRIDENT_RIPTIDE_1, SoundCategory.HOSTILE, 1.2f, 1.6f)
        w.playSound(at, Sound.ENTITY_BREEZE_JUMP, SoundCategory.HOSTILE, 1.0f, 1.4f)
    }

    /** 急接近の軌跡 */
    fun dashTrail(at: Location) {
        val w = at.world
        w.spawnParticle(Particle.DUST, at.clone().add(0.0, 1.0, 0.0), 4, 0.25, 0.5, 0.25, 0.0, SKY)
        w.spawnParticle(Particle.CHERRY_LEAVES, at.clone().add(0.0, 1.0, 0.0), 1, 0.3, 0.4, 0.3, 0.0)
    }

    /** 刀を納める・抜く */
    fun sheathe(at: Location) {
        at.world.playSound(at, Sound.ITEM_ARMOR_EQUIP_IRON, SoundCategory.HOSTILE, 1.2f, 1.7f)
        at.world.playSound(at, Sound.BLOCK_CHAIN_PLACE, SoundCategory.HOSTILE, 0.8f, 1.8f)
    }

    fun draw(at: Location) {
        at.world.playSound(at, Sound.ITEM_ARMOR_EQUIP_NETHERITE, SoundCategory.HOSTILE, 1.2f, 1.6f)
        at.world.playSound(at, Sound.ITEM_TRIDENT_RETURN, SoundCategory.HOSTILE, 0.9f, 1.8f)
    }

    /** 居合の構えの間: 足元に静かな気 */
    fun iaiAura(at: Location, progress: Double) {
        val w = at.world
        val r = 1.2 + 0.4 * progress
        repeat(3) {
            val a = Random.nextDouble(Math.PI * 2)
            w.spawnParticle(Particle.DUST, at.clone().add(cos(a) * r, 0.1, sin(a) * r), 1, 0.0, 0.0, 0.0, 0.0, SKY)
        }
    }

    // ===== 飛ぶ斬撃 =====

    /** 斬撃の弧（center = 真ん中、side = 横の向き（長さ1）、forward = 進む向き） */
    fun wave(center: Location, side: Vector, forward: Vector, halfWidth: Double, high: Boolean) {
        val w = center.world
        val n = 9
        for (i in 0..n) {
            val f = -1.0 + 2.0 * i / n
            // 三日月: 真ん中ほど前に出る
            val bow = (1 - f * f) * 0.5
            val p = center.clone().add(side.clone().multiply(f * halfWidth)).add(forward.clone().multiply(bow))
            w.spawnParticle(Particle.DUST, p, 1, 0.02, 0.08, 0.02, 0.0, if (i % 3 == 0) WHITE_BIG else SKY)
        }
        w.spawnParticle(Particle.SWEEP_ATTACK, center, 1, 0.0, 0.0, 0.0, 0.0)
        if (!high) w.spawnParticle(Particle.CLOUD, center.clone().add(0.0, -0.3, 0.0), 1, halfWidth * 0.4, 0.0, 0.2, 0.01)
    }

    fun waveRelease(at: Location, high: Boolean) {
        val w = at.world
        w.playSound(at, Sound.ENTITY_BREEZE_SHOOT, SoundCategory.HOSTILE, 1.4f, if (high) 1.5f else 1.1f)
        w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.HOSTILE, 1.4f, if (high) 1.3f else 0.8f)
    }

    // ===== 刀 =====

    fun katanaWhirl(at: Location) {
        at.world.playSound(at, Sound.ITEM_TRIDENT_RIPTIDE_1, SoundCategory.HOSTILE, 0.6f, 1.9f)
    }

    fun katanaTrail(at: Location) {
        at.world.spawnParticle(Particle.DUST, at, 2, 0.15, 0.05, 0.15, 0.0, WHITE)
    }

    fun katanaStuck(at: Location) {
        val w = at.world
        w.spawnParticle(Particle.CRIT, at, 12, 0.2, 0.1, 0.2, 0.2)
        w.spawnParticle(Particle.CLOUD, at, 6, 0.2, 0.05, 0.2, 0.02)
        w.playSound(at, Sound.ITEM_TRIDENT_HIT_GROUND, SoundCategory.HOSTILE, 1.4f, 0.8f)
        w.playSound(at, Sound.BLOCK_ANVIL_LAND, SoundCategory.HOSTILE, 0.3f, 1.6f)
    }

    fun katanaCatch(at: Location) {
        at.world.playSound(at, Sound.ITEM_TRIDENT_RETURN, SoundCategory.HOSTILE, 1.2f, 1.4f)
        at.world.playSound(at, Sound.ITEM_ARMOR_EQUIP_IRON, SoundCategory.HOSTILE, 1.0f, 1.5f)
    }

    // ===== 登場・本気・死亡 =====

    fun petals(at: Location, count: Int, spread: Double) {
        at.world.spawnParticle(Particle.CHERRY_LEAVES, at, count, spread, spread * 0.7, spread, 0.0)
    }

    /** 本気: 目が赤くなった瞬間の気の爆発 */
    fun rageBurst(at: Location, radius: Double) {
        val w = at.world
        w.spawnParticle(Particle.DUST, at.clone().add(0.0, 1.6, 0.0), 30, 0.25, 0.1, 0.25, 0.0, RED)
        w.spawnParticle(Particle.CHERRY_LEAVES, at.clone().add(0.0, 1.0, 0.0), 60, radius * 0.4, 0.8, radius * 0.4, 0.0)
        for (i in 0 until 40) {
            val a = Math.PI * 2 * i / 40
            w.spawnParticle(Particle.DUST, at.clone().add(cos(a) * radius, 0.15, sin(a) * radius), 1, 0.0, 0.0, 0.0, 0.0, WHITE_BIG)
        }
        w.playSound(at, Sound.ENTITY_BREEZE_WIND_BURST, SoundCategory.HOSTILE, 1.6f, 0.8f)
        w.playSound(at, Sound.BLOCK_BELL_RESONATE, SoundCategory.HOSTILE, 1.5f, 0.7f)
    }

    /** 本気の間: 赤い目の残り火 */
    fun rageAura(at: Location) {
        at.world.spawnParticle(Particle.DUST, at.clone().add(0.0, 1.62, 0.0), 1, 0.12, 0.04, 0.12, 0.0, RED)
    }

    fun deathBurst(at: Location) {
        val w = at.world
        w.spawnParticle(Particle.CHERRY_LEAVES, at.clone().add(0.0, 1.0, 0.0), 90, 1.0, 1.0, 1.0, 0.0)
        w.spawnParticle(Particle.DUST, at.clone().add(0.0, 1.0, 0.0), 40, 0.5, 0.8, 0.5, 0.0, WHITE_BIG)
        w.playSound(at, Sound.BLOCK_BELL_RESONATE, SoundCategory.HOSTILE, 1.4f, 1.2f)
        w.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.HOSTILE, 1.6f, 0.8f)
    }
}
