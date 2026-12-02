package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha

import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component
import org.bukkit.entity.Player
import java.util.UUID

/**
 * アルファの体勢（崩し）のバー。HP のボスバーの下に、同じ人たちに見せる。
 * ジャストガードでたまり、満タンで崩れる（崩れている間は赤く光る）。
 */
class AlphaPostureBar(private val boss: AlphaBoss, private val name: Component, private val brokenName: Component) {

    private val bar: BossBar = BossBar.bossBar(name, 0f, BossBar.Color.WHITE, BossBar.Overlay.NOTCHED_20)

    private val viewers = HashMap<UUID, Player>()

    fun update(age: Int, ratio: Double, broken: Boolean) {
        bar.progress(ratio.toFloat().coerceIn(0f, 1f))
        val color = when {
            broken -> if (age / 4 % 2 == 0) BossBar.Color.RED else BossBar.Color.WHITE
            ratio >= 0.75 -> BossBar.Color.YELLOW
            else -> BossBar.Color.WHITE
        }
        if (bar.color() != color) bar.color(color)
        val n = if (broken) brokenName else name
        if (bar.name() != n) bar.name(n)
        if (age % 10 == 0) refreshViewers()
    }

    private fun refreshViewers() {
        val entity = boss.entity
        val range = boss.settings.barRange * boss.settings.barRange
        viewers.values.removeIf { !it.isOnline }
        for (p in boss.plugin.server.onlinePlayers) {
            val near = p.world == entity.world && p.location.distanceSquared(entity.location) <= range
            if (near) {
                if (viewers.put(p.uniqueId, p) !== p) p.showBossBar(bar)
            } else if (viewers.remove(p.uniqueId) != null) {
                p.hideBossBar(bar)
            }
        }
    }

    fun close() {
        viewers.keys.forEach { boss.plugin.server.getPlayer(it)?.hideBossBar(bar) }
        viewers.clear()
    }
}
