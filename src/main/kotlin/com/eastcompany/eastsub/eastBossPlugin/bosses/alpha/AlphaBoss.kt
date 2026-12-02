package com.eastcompany.eastsub.eastBossPlugin.bosses.alpha

import com.eastcompany.eastsub.eastBossPlugin.Names
import com.eastcompany.eastsub.eastBossPlugin.boss.Boss
import com.eastcompany.eastsub.eastBossPlugin.boss.BossSpawn
import com.eastcompany.eastsub.eastBossPlugin.boss.BossType
import com.eastcompany.eastsub.eastBossPlugin.boss.phase.BossPhase
import com.eastcompany.eastsub.eastBossPlugin.boss.sound.SoundCue
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill.AlphaBrokenSkill
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill.AlphaComboSkill
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill.AlphaIaiSkill
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill.AlphaOugiSkill
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill.AlphaRetrieveSkill
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill.AlphaStrikeSkill
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill.AlphaThrowSkill
import com.eastcompany.eastsub.eastBossPlugin.bosses.alpha.skill.AlphaWaveSkill
import com.eastcompany.eastsub.eastBossPlugin.model.SwordSweep
import com.eastcompany.eastsub.eastBossPlugin.skill.BossSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.common.ChainSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.common.PerformSkill
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Facing
import com.eastcompany.eastsub.eastBossPlugin.skill.util.Ground
import com.eastcompany.eastsub.eastBossPlugin.skill.util.TargetFinder
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Sound
import org.bukkit.entity.Entity
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.entity.TNTPrimed
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.util.Vector
import java.util.UUID
import kotlin.math.abs
import kotlin.random.Random

/** アルファ（本気）（設定: bosses/alpha.yml） */
object AlphaType : BossType {
    override val id = "alpha"
    override val icon: ItemStack get() = ItemStack.of(Material.NETHERITE_SWORD)
    override fun create(spawn: BossSpawn): Boss = AlphaBoss(spawn)
}

/**
 * アルファ（本気）。チュートリアルで戦い方を教えたアルファが、白い羽織に刀を持ち、一言も喋らずに立ちはだかる。
 * 隙が一切なく、ジャストガードで隙を作って殴り返す戦い。
 *
 * - 弾く: ふつうの攻撃は全部刀で弾かれる（飛び道具・燃焼も効かない）。技の合間に殴ると、ときどき受け流して返し斬り
 * - 反撃の間: ボスの攻撃をジャストガードした本人にだけ、counter.window-ticks の間、counter.hits 回まで攻撃が通る
 *   （その人にだけ、ボスのまわりに金の光と鈴の音）
 * - 体勢（崩し）: ジャストガードと反撃でたまり、満タンで崩れる（膝をつく大きな隙。全員の攻撃が通る）。体勢のバーで見える
 * - 合図: どの振りも、当たる少し前に刃が光って音が鳴る（白 = ジャストガードできる / 赤 = できない。避ける）
 * - 動き: 歩かずに小刻みなステップ。遠いと残像を引いて一気に詰める（急接近）
 * - 学習: 相手ごとに、どの技が通ったかを覚え、通りやすい技ほど出す（[AlphaLearning]）。癖を見抜くと、
 *   目から横へ赤い光が流れ、低い金属音が鳴って、その技を続けて出す
 * - 剣投げ: バックステップから刀を投げ、ブーメランのように戻す。ジャストガードで弾くと地面に刺さり、
 *   拾いに行くまで素手（蹴りと掌底だけ。攻撃が少し通る）
 * - HP が rage-health-ratio 以下で本気: 赤い目になる。連撃が長くなり、振りの後に一拍遅れた残像の斬り、飛ぶ斬撃の二連
 * - HP が final-health-ratio 以下で奥義: いちばん癖を読んだ相手に、その人に一番通った技を続け、最後に居合の一閃
 * - 言葉は一切使わない（登場も、倒したときも、倒れるときも、動きと光と音だけ）
 *
 * エンティティの AI は使わない（[usesEntityAi] = false）。移動はステップと技でテレポートして行う。
 */
class AlphaBoss(spawn: BossSpawn) : Boss(spawn) {

    override val usesEntityAi: Boolean get() = false
    override val canStartSkillInAir: Boolean get() = true
    override val hurtSounds: List<SoundCue> get() = HURT

    /**
     * どの技も、今の姿勢から BLEND_TICKS かけてなめらかに次の動きへ移り、終わりも BLEND_TICKS かけて構えへ戻る。
     * モデルの側（build_alpha.py）で、アニメの頭を同じ長さだけ削ってあるので、刃の当たる瞬間はずれない。
     * 頭がもともと短い動き（[QUICK_ANIMATIONS]）は削らずに、すぐ移る
     */
    override fun blendInTicks(animation: String): Int = if (animation in QUICK_ANIMATIONS) 1 else BLEND_TICKS
    override fun blendOutTicks(animation: String): Int = BLEND_TICKS

    val learning = AlphaLearning(config)
    val waves = AlphaWaves(this)

    // ===== 状態 =====

    /** 本気（赤い目） */
    var isRaging = false
        private set

    /** 刀を鞘に納めているか（居合の構え・登場の前） */
    var isSheathed = true
        private set

    /** 刀が手を離れているか（投げている・弾かれて刺さっている） */
    var katanaAway = false
        private set

    /** 刀を弾かれて素手か（地面に刺さった刀を拾うまで） */
    var isDisarmed = false
        private set

    /** 崩れているか */
    var isBroken = false
        private set

    /** 刺さっている刀の場所 */
    val stuckKatanaAt: Location? get() = katana?.stuckAt

    /** この相手を狙う（奥義・返し斬り）。狙えなければ一番近い相手 */
    var focusTarget: LivingEntity? = null

    private var katana: AlphaKatana? = null
    private val katanaModel = config.string(Names.BossConfig.KATANA_MODEL, "alpha_katana")

    // ===== 設定（extra） =====
    private val stepMin = config.double(Names.BossConfig.STEP_DISTANCE_MIN, 1.0).coerceAtLeast(0.3)
    private val stepMax = config.double(Names.BossConfig.STEP_DISTANCE_MAX, 1.7).coerceAtLeast(stepMin)
    private val stepTicks = config.int(Names.BossConfig.STEP_TICKS, 2).coerceAtLeast(1)
    private val pauseMin = config.int(Names.BossConfig.STEP_PAUSE_MIN, 2).coerceAtLeast(0)
    private val pauseMax = config.int(Names.BossConfig.STEP_PAUSE_MAX, 6).coerceAtLeast(pauseMin)
    private val preferredDistance = config.double(Names.BossConfig.PREFERRED_DISTANCE, 3.2)
    private val closeInDistance = config.double(Names.BossConfig.CLOSE_IN_DISTANCE, 5.5)
    private val backOffDistance = config.double(Names.BossConfig.BACK_OFF_DISTANCE, 1.8)
    private val homeRadius = config.double(Names.BossConfig.HOME_RADIUS, 14.0).coerceAtLeast(2.0)

    private val dashInDistance = config.double(Names.BossConfig.DASH_IN_DISTANCE, 7.5)
    private val dashInChance = config.double(Names.BossConfig.DASH_IN_CHANCE, 0.5).coerceIn(0.0, 1.0)
    private val dashInSpeed = config.double(Names.BossConfig.DASH_IN_SPEED, 1.3).coerceAtLeast(0.2)
    private val dashInMaxTicks = config.int(Names.BossConfig.DASH_IN_MAX_TICKS, 10).coerceAtLeast(1)
    private val dashInStop = config.double(Names.BossConfig.DASH_IN_STOP_DISTANCE, 2.8)
    private val dashInCooldown = config.int(Names.BossConfig.DASH_IN_COOLDOWN_TICKS, 50)

    private val deflectPush = config.double(Names.BossConfig.DEFLECT_PUSH, 0.35)
    /** 弾いた後にガード→ジャブ（skills.guard_jab）を返す割合と、次にできるまでの tick */
    private val jabChance = config.double(Names.BossConfig.JAB_CHANCE, 1.0).coerceIn(0.0, 1.0)
    private val jabCooldown = config.int(Names.BossConfig.JAB_COOLDOWN_TICKS, 16)

    private val counterTicks = config.int(Names.BossConfig.COUNTER_WINDOW_TICKS, 30).coerceAtLeast(1)
    private val counterHits = config.int(Names.BossConfig.COUNTER_HITS, 2).coerceAtLeast(1)

    private val postureMax = config.double(Names.BossConfig.POSTURE_MAX, 100.0).coerceAtLeast(1.0)
    private val posturePerGuard = config.double(Names.BossConfig.POSTURE_PER_JUST_GUARD, 12.0)
    private val posturePerCounter = config.double(Names.BossConfig.POSTURE_PER_COUNTER_HIT, 4.0)
    private val posturePerReflect = config.double(Names.BossConfig.POSTURE_PER_REFLECT, 30.0)
    private val postureDecayDelay = config.int(Names.BossConfig.POSTURE_DECAY_DELAY_TICKS, 80)
    private val postureDecay = config.double(Names.BossConfig.POSTURE_DECAY_PER_TICK, 0.4)
    private val brokenDamageMultiplier = skillSection(BROKEN).double(Names.SkillConfig.TAKEN_DAMAGE_MULTIPLIER, 1.3)

    private val unarmedDamageMultiplier = config.double(Names.BossConfig.UNARMED_DAMAGE_MULTIPLIER, 0.5)
    private val unarmedPostureMultiplier = config.double(Names.BossConfig.UNARMED_POSTURE_MULTIPLIER, 2.0)
    private val unarmedMaxTicks = config.int(Names.BossConfig.UNARMED_MAX_TICKS, 200)

    private val readRepeat = config.int(Names.BossConfig.READ_REPEAT, 2).coerceAtLeast(0)

    private val postureBar = AlphaPostureBar(
        this,
        config.component(Names.BossConfig.POSTURE_BAR_NAME, def = "<white>体勢"),
        config.component(Names.BossConfig.POSTURE_BAR_BROKEN_NAME, def = "<red><bold>崩れた"),
    )

    // ===== 内部の状態 =====
    lateinit var home: Location
        private set
    private var age = 0

    private var posture = 0.0
    private var lastPostureAge = 0
    private var pendingBreak = false

    private class Window(val until: Int, var hits: Int)
    private val counterWindows = HashMap<UUID, Window>()
    private val lastDeflect = HashMap<UUID, Int>()
    /** 弾いた近接攻撃の相手（次の tick にガード→ジャブを返す。ダメージの処理中には技を切り替えない） */
    private var jabFrom: LivingEntity? = null
    private var jabCooldownLeft = 0

    /** 見抜いた技（相手 → (技ID, 残り回数)） */
    private val forced = HashMap<UUID, Pair<String, Int>>()
    private var readUntil = -1

    /** 学習に数える、技の外から届くダメージ（斬撃・投げた刀）の技ID */
    private var pendingMove: String? = null

    private var whiteEdge = false
    private var redEdge = false
    private var shownParts = HashMap<String, Boolean>()

    // ステップ・急接近
    private var stepLeft = 0
    private var stepVec = Vector()
    private var pause = 0
    private var strafeSign = if (Random.nextBoolean()) 1.0 else -1.0
    private var zigSign = 1.0
    private var footTarget: LivingEntity? = null
    private var dashLeft = 0
    private var dashActive = false
    private var dashCooldownLeft = 0

    private var disarmedSince = 0
    private val lastPicks = ArrayDeque<String>()

    private val afterimages = mutableListOf<AlphaAfterimage>()

    private class Echo(
        val image: AlphaAfterimage?,
        val at: Location,
        val start: Int,
        val window: IntRange,
        val radius: Double,
        val degrees: Double,
        val damage: Double,
        val moveId: String,
    ) {
        val hit = HashSet<UUID>()
    }
    private val echoes = mutableListOf<Echo>()

    // ===== 技 =====

    /** 技ID → 一振りの技（奥義で続けて出す候補・見抜いた技を探すのに使う） */
    private val strikes = LinkedHashMap<String, AlphaStrikeSkill>()
    private lateinit var unarmedSkills: List<BossSkill>
    private lateinit var jabSkill: AlphaStrikeSkill

    override fun createPhases(): List<BossPhase> {
        val rageRatio = config.double(Names.BossConfig.RAGE_HEALTH_RATIO, 0.5)
        val finalRatio = config.double(Names.BossConfig.FINAL_HEALTH_RATIO, 0.2)

        val pieces = PIECES.map { strike(it) }
        val combo = combo(COMBO, pieces)
        val comboRage = combo(COMBO_RAGE, pieces)
        val flashThrust = strike(FLASH_THRUST)
        val pommelCombo = ChainSkill(POMMEL_COMBO, listOf(strike(POMMEL), strike(POMMEL_FOLLOW)),
            skillSection(POMMEL_COMBO).int(Names.SkillConfig.WEIGHT, 2))
        val thrustRed = strike(THRUST_RED)
        val sweepRed = strike(SWEEP_RED)
        val iai = AlphaIaiSkill(IAI, AlphaIaiSkill.Settings.load(skillSection(IAI), skillSection(IAI_COUNTER), skillSection(IAI_DRAW)),
            this, strike(IAI_COUNTER), strike(IAI_DRAW))
        val waveLow = wave(WAVE_LOW)
        val waveHigh = wave(WAVE_HIGH)
        val waveDouble = wave(WAVE_DOUBLE)
        val throwSkill = AlphaThrowSkill(THROW, AlphaThrowSkill.Settings.load(THROW, skillSection(THROW)), this)
        jabSkill = AlphaStrikeSkill(GUARD_JAB, AlphaStrikeSkill.Settings.load(skillSection(GUARD_JAB)), this, learnable = false)
        unarmedSkills = listOf(strike(KICK), strike(PALM),
            AlphaRetrieveSkill(RETRIEVE, AlphaRetrieveSkill.Settings.load(skillSection(RETRIEVE)), this))

        val normal = listOf(combo, flashThrust, pommelCombo, thrustRed, sweepRed, iai, waveLow, waveHigh, throwSkill)
        val rage = listOf(comboRage, flashThrust, pommelCombo, thrustRed, sweepRed, iai, waveDouble, waveLow, waveHigh, throwSkill)
        return listOf(
            BossPhase(NORMAL, 1.0, normal),
            BossPhase(RAGE, rageRatio, rage),
            BossPhase(FINAL, finalRatio, rage + ougi()),
        )
    }

    private fun strike(id: String): AlphaStrikeSkill =
        AlphaStrikeSkill(id, AlphaStrikeSkill.Settings.load(skillSection(id)), this).also { strikes[id] = it }

    private fun combo(id: String, pieces: List<AlphaStrikeSkill>): AlphaComboSkill {
        val s = skillSection(id)
        return AlphaComboSkill(id, pieces, s.int(Names.SkillConfig.CHAIN_MIN, 2), s.int(Names.SkillConfig.CHAIN_MAX, 4),
            s.int(Names.SkillConfig.WEIGHT, 6), this)
    }

    private fun wave(id: String) = AlphaWaveSkill(id, AlphaWaveSkill.Settings.load(skillSection(id)), this)

    private fun ougi(): AlphaOugiSkill {
        val finale = AlphaStrikeSkill(OUGI_DRAW, AlphaStrikeSkill.Settings.load(skillSection(OUGI_DRAW)), this)
        val candidates = (PIECES + listOf(FLASH_THRUST, THRUST_RED, SWEEP_RED)).mapNotNull { id -> strikes[id]?.let { id to it } }.toMap()
        return AlphaOugiSkill(OUGI, AlphaOugiSkill.Settings.load(skillSection(OUGI), skillSection(OUGI_DRAW)), this, candidates, finale)
    }

    private fun brokenSkill() = AlphaBrokenSkill(BROKEN, AlphaBrokenSkill.Settings.load(skillSection(BROKEN)), this)

    private fun perform(id: String, onTick: (Boss, Int) -> Unit = { _, _ -> }): PerformSkill =
        PerformSkill(id, PerformSkill.Settings.load(skillSection(id)), emptyList(), onTick)

    // ===== 召喚・毎tick =====

    override fun onSpawn() {
        entity.setAI(false)
        home = entity.location.clone()
        isSheathed = true
        applyParts(force = true)
        playLoop(STANCE, lerpTicks = 4)
        queueSkill(spawnIntro())
    }

    override fun onTick() {
        age++
        if (entity.hasAI()) entity.setAI(false)
        // 召喚直後はモデルの表示がまだ届いていないことがあるので、少し後にもう一度合わせる
        if (age == 5 || age == 40) applyParts(force = true)
        if (!isDying) settle()

        waves.tick()
        katana?.tick()
        afterimages.removeAll { !it.tick() }
        tickEchoes()
        tickCounterWindows()
        tickPosture()
        if (readUntil in 0..age) {
            readUntil = -1
            applyParts()
        }
        if (jabCooldownLeft > 0) jabCooldownLeft--
        if (dashCooldownLeft > 0) dashCooldownLeft--
        if (isRaging && age % 4 == 0) AlphaFx.rageAura(entity.location)
        postureBar.update(age, posture / postureMax, isBroken)

        // 崩れた: 今の技を止めて膝をつく
        if (pendingBreak && !isBroken) {
            pendingBreak = false
            endDash()
            stepLeft = 0
            AlphaFx.postureBreak(chest())
            interruptWith(brokenSkill())
            return
        }

        // 効かない攻撃を弾いた: 刀で受けた構えから、その相手へジャブ（技の合間ならすぐ。技の途中なら、その技の直後に間を空けず）
        val from = jabFrom
        if (from != null) {
            jabFrom = null
            if (TargetFinder.isValidTarget(this, from) && !hasQueuedSkill) {
                val now = currentSkill
                if (now == null) {
                    stepLeft = 0
                    endDash()
                    focusTarget = from
                    interruptWith(jabSkill)
                    return
                }
                if (now !== jabSkill && now.id !in NO_JAB_AFTER) {
                    focusTarget = from
                    queueSkill(jabSkill)
                }
            }
        }

        if (currentSkill == null && !hasQueuedSkill) footwork() else {
            stepLeft = 0
            endDash()
        }
        if (currentSkill == null && !hasQueuedSkill && focusTarget != null) focusTarget = null
    }

    override fun onPhaseChange(from: BossPhase?, to: BossPhase) {
        if (from == null) return
        when (to.id) {
            RAGE -> queueSkill(rageShift())
            FINAL -> {
                // 本気の演出より先にここまで削られたら、その場で本気になる
                if (!isRaging) enrage()
                queueSkill(ougi())
            }
        }
    }

    // ===== 弾く・反撃の間・崩し =====

    override fun modifyIncomingDamage(event: EntityDamageByEntityEvent) {
        super.modifyIncomingDamage(event)
        if (isBroken) event.damage *= brokenDamageMultiplier
    }

    /**
     * ふつうの攻撃は全部弾く。通るのは:
     *   ・崩れている間（全員・全部）
     *   ・素手の間の近接攻撃（unarmed.damage-multiplier 倍）
     *   ・反撃の間（ジャストガードした本人の近接攻撃を counter.hits 回）
     * 居合の構えに打ち込むと、弾いたうえで返し斬りされる
     */
    override fun interceptDamage(event: EntityDamageEvent): Boolean {
        if (isDying) return false
        if (isBroken) return false
        val byEntity = event as? EntityDamageByEntityEvent
        val attacker = byEntity?.let { attackerOf(it.damager) } as? Player
        val melee = byEntity != null && byEntity.damager is Player
        if (melee && attacker != null) {
            val iai = currentSkill as? AlphaIaiSkill
            if (iai != null && iai.isHolding) {
                iai.struck(attacker)
                deflect(attacker, true)
                return true
            }
            if (isDisarmed) {
                event.damage *= unarmedDamageMultiplier
                return false
            }
            if (consumeCounter(attacker)) {
                addPosture(posturePerCounter)
                AlphaFx.counterHit(chest())
                return false
            }
        }
        deflect(attacker, melee)
        return true
    }

    /** 弾いた（火花と金属音。近接なら相手を押し返し、ガードの構えからジャブを返す） */
    private fun deflect(attacker: Player?, melee: Boolean) {
        if (attacker == null) return
        val last = lastDeflect[attacker.uniqueId]
        if (last == null || age - last >= 3) {
            lastDeflect[attacker.uniqueId] = age
            val mid = chest().add(attacker.eyeLocation.toVector().subtract(chest().toVector()).normalize().multiply(0.6))
            AlphaFx.deflect(mid)
        }
        if (!melee) return
        val away = attacker.location.toVector().subtract(entity.location.toVector()).setY(0)
        if (away.lengthSquared() > 1e-4) attacker.velocity = away.normalize().multiply(deflectPush).setY(0.12)
        if (!isDisarmed && !isSheathed && jabCooldownLeft <= 0 && Random.nextDouble() < jabChance) {
            jabCooldownLeft = jabCooldown
            jabFrom = attacker
        }
    }

    private fun consumeCounter(player: Player): Boolean {
        val w = counterWindows[player.uniqueId] ?: return false
        if (w.until < age || w.hits <= 0) {
            counterWindows.remove(player.uniqueId)
            return false
        }
        w.hits--
        if (w.hits <= 0) counterWindows.remove(player.uniqueId)
        return true
    }

    private fun tickCounterWindows() {
        val it = counterWindows.entries.iterator()
        while (it.hasNext()) {
            val (id, w) = it.next()
            if (w.until < age) {
                it.remove()
                continue
            }
            if (age % 3 == 0) plugin.server.getPlayer(id)?.let { AlphaFx.counterGlint(it, chest()) }
        }
    }

    private fun addPosture(amount: Double) {
        if (isBroken || amount <= 0) return
        posture = (posture + amount).coerceAtMost(postureMax)
        lastPostureAge = age
        if (posture >= postureMax) pendingBreak = true
    }

    private fun tickPosture() {
        if (isBroken || posture <= 0) return
        if (age - lastPostureAge > postureDecayDelay) posture = (posture - postureDecay).coerceAtLeast(0.0)
    }

    /** 崩れ始め・立ち直り（[AlphaBrokenSkill]）。立ち直ると体勢は 0 に戻る */
    fun setBroken(broken: Boolean) {
        if (isBroken == broken) return
        isBroken = broken
        if (!broken) posture = 0.0
        edgeGlow(false, false)
        edgeGlow(false, true)
    }

    // ===== ジャストガード・学習 =====

    override fun onJustGuard(player: Player) {
        if (isDying) return
        recordOutcome(player, AlphaLearning.Outcome.JUST_GUARD)
        counterWindows[player.uniqueId] = Window(age + counterTicks, counterHits)
        AlphaFx.counterOpen(player, chest())
        addPosture(posturePerGuard * if (isDisarmed) unarmedPostureMultiplier else 1.0)
    }

    override fun onLateGuard(player: Player) {
        recordOutcome(player, AlphaLearning.Outcome.GUARD)
    }

    @Suppress("DEPRECATION")
    override fun onDamagePlayer(player: Player, event: EntityDamageByEntityEvent) {
        // 盾で防いだぶんは onLateGuard で数える
        val blocked = player.isBlocking && event.isApplicable(EntityDamageEvent.DamageModifier.BLOCKING) &&
            event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING) < 0
        if (!blocked) recordOutcome(player, AlphaLearning.Outcome.HIT)
        // 倒す一撃なら、次は血振り
        if (isDying || hasQueuedSkill) return
        if (event.finalDamage >= player.health + player.absorptionAmount) queueSkill(perform(CHIBURI))
    }

    private fun recordOutcome(player: Player, outcome: AlphaLearning.Outcome) {
        val move = pendingMove ?: learning.currentMove ?: return
        learning.record(player.uniqueId, move, outcome)?.let { onRead(it) }
    }

    /** 技を始めた（学習に数える） */
    fun beginMove(id: String, target: LivingEntity?) {
        learning.begin(id, (target as? Player)?.uniqueId)
    }

    /** 技が終わった（何も起きなければ「かわされた」として数える） */
    fun endMove(id: String) {
        learning.end(id)?.let { onRead(it) }
    }

    /** 癖を見抜いた: 目から流れる赤い光と低い金属音。その技をその相手に続けて出す */
    private fun onRead(read: Pair<UUID, String>) {
        val (player, move) = read
        if (readRepeat > 0) forced[player] = move to readRepeat
        showRead(36)
        AlphaFx.read(entity.location.add(0.0, entity.height * 0.82, 0.0))
    }

    /** 目から流れる赤い光を ticks の間見せる */
    fun showRead(ticks: Int) {
        readUntil = age + ticks
        applyParts()
    }

    /**
     * 見抜いた技のうち、ids に入っているものを1回分使う（連撃がその部品から始めるときなど）。
     * 使ったら技ID、無ければ null
     */
    fun takeForced(ids: Set<String>): String? {
        val t = mainTarget()?.uniqueId ?: return null
        val (move, left) = forced[t] ?: return null
        if (move !in ids) return null
        if (left <= 1) forced.remove(t) else forced[t] = move to left - 1
        return move
    }

    /** 技（top-level）が覚えている技ID（学習の倍率と、見抜いた技を探すのに使う） */
    private fun learnKeys(skill: BossSkill): Set<String> = when (skill) {
        is AlphaComboSkill -> skill.pieceIds
        is AlphaIaiSkill -> setOf(IAI_COUNTER, IAI_DRAW)
        is AlphaStrikeSkill, is AlphaWaveSkill, is AlphaThrowSkill -> setOf(skill.id)
        else -> if (skill.id == POMMEL_COMBO) setOf(POMMEL) else emptySet()
    }

    /**
     * 次の技を選ぶ: 見抜いた技があればそれ、無ければ「技の重み × 今の標的への通りやすさ」で選ぶ。
     * 同じ技は3回続けない。素手の間は素手の技だけ（長く素手でいると、必ず刀を拾いに行く）
     */
    override fun pickSkill(skills: List<BossSkill>): BossSkill? {
        if (isBroken) return null
        if (isDisarmed) {
            val retrieve = unarmedSkills.last()
            if (age - disarmedSince > unarmedMaxTicks && retrieve.canStart(this)) return retrieve
            return weightedPick(unarmedSkills.filter { it.canStart(this) && it.weight > 0 }, null)
        }
        val target = mainTarget()
        val candidates = skills.filter { it.weight > 0 && it.canStart(this) }
        if (candidates.isEmpty()) return null
        // 見抜いた技
        target?.let { t ->
            val (move, left) = forced[t.uniqueId] ?: return@let
            val skill = candidates.firstOrNull { move in learnKeys(it) } ?: return@let
            if (skill !is AlphaComboSkill) {
                if (left <= 1) forced.remove(t.uniqueId) else forced[t.uniqueId] = move to left - 1
            }
            remember(skill)
            return skill
        }
        val varied = candidates.filterNot { c -> lastPicks.size >= 2 && lastPicks.all { it == c.id } }.ifEmpty { candidates }
        return weightedPick(varied, target?.uniqueId)?.also { remember(it) }
    }

    private fun weightedPick(skills: List<BossSkill>, target: UUID?): BossSkill? {
        if (skills.isEmpty()) return null
        val weights = skills.map { s ->
            val keys = learnKeys(s)
            val m = when {
                target == null || keys.isEmpty() -> 1.0
                s is AlphaComboSkill -> s.learnMultiplier()
                else -> keys.maxOf { learning.multiplier(target, it) }
            }
            s.weight.coerceAtLeast(1) * m
        }
        var roll = Random.nextDouble(weights.sum())
        for ((i, s) in skills.withIndex()) {
            roll -= weights[i]
            if (roll < 0) return s
        }
        return skills.last()
    }

    private fun remember(skill: BossSkill) {
        lastPicks.addLast(skill.id)
        while (lastPicks.size > 2) lastPicks.removeFirst()
    }

    // ===== 標的 =====

    /** 狙う相手（focusTarget が range 以内で狙えればその人、無ければ一番近い相手） */
    fun pickTarget(range: Double): LivingEntity? {
        val f = focusTarget
        if (f != null && TargetFinder.isTargetable(this, f) && f.location.distance(entity.location) <= range) return f
        return TargetFinder.findNearest(this, range)
    }

    /** 今の主な標的（search-range 以内） */
    fun mainTarget(): LivingEntity? = pickTarget(settings.searchRange)

    /** range 以内で、いちばん癖を読んでいる相手 */
    fun mostExposedTarget(range: Double): LivingEntity? =
        entity.getNearbyEntities(range, range, range)
            .filterIsInstance<Player>()
            .filter { TargetFinder.isTargetable(this, it) }
            .maxByOrNull { learning.exposure(it.uniqueId) }

    /**
     * 技の外から届くダメージ（斬撃・投げた刀・残像の斬り）を与える。学習では moveId の結果として数える。
     * perilous ならジャストガードもガードも効かない
     */
    fun strike(victim: LivingEntity, damage: Double, moveId: String, perilous: Boolean) {
        val before = pendingMove
        pendingMove = moveId
        try {
            victim.noDamageTicks = 0
            if (perilous) unblockable(victim) { victim.damage(damage, entity) } else victim.damage(damage, entity)
        } finally {
            pendingMove = before
        }
    }

    // ===== 刀 =====

    /** 刀を鞘に納める・抜く（居合・登場） */
    fun setSheathed(sheathed: Boolean) {
        if (isSheathed == sheathed) return
        isSheathed = sheathed
        applyParts()
    }

    /** 刀を投げる（手から刀を隠す） */
    fun throwKatana(target: LivingEntity?, spec: AlphaKatana.Spec) {
        val from = entity.location.add(0.0, entity.height * 0.62, 0.0).add(Facing.forward(entity).multiply(0.8))
        val aim = target?.let { it.location.add(0.0, it.height * 0.5, 0.0).toVector().subtract(from.toVector()) }
            ?: Facing.forward(entity)
        val k = AlphaKatana.launch(this, katanaModel, from, aim, spec, target) ?: return
        katana = k
        katanaAway = true
        applyParts()
    }

    /** 戻ってきた刀をつかんだ */
    fun onKatanaCaught() {
        katana = null
        katanaAway = false
        applyParts()
        AlphaFx.katanaCatch(entity.location)
    }

    /** 投げた刀をジャストガードで弾かれた */
    @Suppress("UNUSED_PARAMETER")
    fun onKatanaReflected(by: Player) {
        addPosture(posturePerReflect)
    }

    /** 弾かれた刀が地面に刺さった: 素手になる */
    @Suppress("UNUSED_PARAMETER")
    fun onKatanaStuck(at: Location) {
        isDisarmed = true
        disarmedSince = age
        stopAnimation(STANCE)
        playLoop(UNARMED, lerpTicks = 4)
    }

    /** 刺さった刀を拾った */
    fun pickUpKatana() {
        katana?.close()
        katana = null
        isDisarmed = false
        katanaAway = false
        applyParts()
        stopAnimation(UNARMED)
        playLoop(STANCE, lerpTicks = 4)
        AlphaFx.draw(entity.location)
    }

    /** 刀を拾いに行く選ばれやすさ（素手の間が長いほど大きい） */
    fun retrieveWeight(): Int = 2 + (age - disarmedSince) / 20

    /** 刃の切っ先（刀を持っていなければ null） */
    fun bladeTip(): Location? {
        if (isSheathed || katanaAway) return null
        val bone = findBone(BLADE_BONE) ?: return null
        val frame = SwordSweep.frameOf(bone, entity.location) ?: return null
        val a = frame.pointA()
        val b = frame.pointB()
        val p = frame.position
        val tip = if (a.distanceSquared(p) > b.distanceSquared(p)) a else b
        return Location(entity.world, tip.x.toDouble(), tip.y.toDouble(), tip.z.toDouble())
    }

    /** 刃の合図の光（白 = ジャストガードできる / 赤 = できない） */
    fun edgeGlow(on: Boolean, red: Boolean) {
        if (red) redEdge = on else whiteEdge = on
        applyParts()
    }

    // ===== 残像 =====

    fun spawnAfterimage(at: Location, animation: String, loop: Boolean, life: Int, tint: Int, speed: Float = 1f): AlphaAfterimage? {
        if (afterimages.size >= MAX_AFTERIMAGES) return null
        val parts = mapOf(
            KATANA_BONE to !isSheathed, SAYA_HILT_BONE to isSheathed,
            EYES to isRaging, READ to false, EDGE to false, RED_EDGE to false,
        )
        val image = AlphaAfterimage.create(this, at, animation, loop, life, tint, parts, speed) ?: return null
        afterimages += image
        return image
    }

    /** 急接近の軌跡に残す残像 */
    fun dashAfterimage() {
        spawnAfterimage(entity.location, DASH, true, 6, if (isRaging) TINT_RAGE else TINT_SKY)
    }

    /**
     * 本気: 振り始めた所に残像を残し、一拍遅れて同じ振りが扇の範囲に当たる（白い合図つき。ジャストガードできる）
     */
    fun spawnEcho(at: Location, animation: String, window: IntRange, radius: Double, degrees: Double, damage: Double, moveId: String, speed: Float = 1f) {
        val image = spawnAfterimage(at, animation, false, window.last + 10, TINT_RAGE, speed)
        echoes += Echo(image, at.clone(), age, window, radius, degrees, damage, moveId)
    }

    private fun tickEchoes() {
        val it = echoes.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val t = age - e.start
            if (t == (e.window.first - 4).coerceAtLeast(0)) AlphaFx.cue(e.at.clone().add(0.0, 1.4, 0.0), false)
            if (t in e.window) hitArc(e)
            if (t > e.window.last + 10) it.remove()
        }
    }

    private fun hitArc(e: Echo) {
        val f = Facing.dirOfYaw(e.at.yaw)
        val cosLimit = Math.cos(Math.toRadians(e.degrees / 2))
        val center = e.at
        for (v in center.world.getNearbyEntities(center, e.radius + 1.0, 3.0, e.radius + 1.0)) {
            if (v !is LivingEntity || v.uniqueId in e.hit || !TargetFinder.isValidTarget(this, v)) continue
            val d = Vector(v.location.x - center.x, 0.0, v.location.z - center.z)
            val dist = d.length()
            val dy = v.location.y - center.y
            if (dist > e.radius + v.width / 2 || dy < -1.5 || dy > 2.5) continue
            if (dist > 0.6 && d.multiply(1 / dist).dot(f) < cosLimit) continue
            e.hit += v.uniqueId
            strike(v, e.damage, e.moveId, perilous = false)
        }
        center.world.spawnParticle(org.bukkit.Particle.SWEEP_ATTACK, center.clone().add(f.clone().multiply(1.4)).add(0.0, 1.0, 0.0), 1)
    }

    // ===== 登場・本気・奥義・死亡 =====

    /** 登場: 刀を納めて静かに立ち、顔を上げ、ゆっくり抜いて構える */
    private fun spawnIntro(): BossSkill {
        val section = skillSection(SPAWN_INTRO)
        val drawTick = section.int(Names.SkillConfig.DRAW_TICK, 30)
        return perform(SPAWN_INTRO) { _, tick ->
            if (tick == 0) AlphaFx.petals(entity.location.add(0.0, 1.0, 0.0), 30, 1.2)
            if (tick == 18) AlphaFx.sheathe(entity.location)
            if (tick == drawTick) {
                setSheathed(false)
                AlphaFx.draw(entity.location)
            }
            if (tick == drawTick + 10) AlphaFx.swing(entity, false)
        }
    }

    /** 本気: 刀を下げて目を手で覆い、振り払うと赤い目で構え直す（change-tick で目が赤くなり、周りを吹き飛ばす） */
    private fun rageShift(): BossSkill {
        val section = skillSection(RAGE_SHIFT)
        val changeTick = section.int(Names.SkillConfig.CHANGE_TICK, 21)
        val radius = section.double(Names.SkillConfig.IMPACT_RADIUS, 5.0)
        val push = section.double(Names.SkillConfig.KNOCKBACK, 1.1)
        return perform(RAGE_SHIFT) { _, tick ->
            if (tick < changeTick && tick % 3 == 0) AlphaFx.petals(entity.location.add(0.0, 1.2, 0.0), 3, 0.6)
            if (tick == changeTick) {
                enrage()
                AlphaFx.rageBurst(entity.location, radius)
                for (e in entity.getNearbyEntities(radius, 3.0, radius)) {
                    if (e !is LivingEntity || !TargetFinder.isValidTarget(this, e)) continue
                    val away = e.location.toVector().subtract(entity.location.toVector()).setY(0)
                    if (away.lengthSquared() < 1e-4) continue
                    e.velocity = away.normalize().multiply(push).setY(0.4)
                }
            }
        }
    }

    private fun enrage() {
        if (isRaging) return
        isRaging = true
        applyParts()
    }

    override fun playVanishEffect() {
        AlphaFx.deathBurst(entity.location)
    }

    override fun onDyingTick(deathAge: Int) {
        val at = entity.location
        if (deathAge == 1) {
            katana?.close()
            katana = null
            katanaAway = false
            isDisarmed = false
            isSheathed = false
            whiteEdge = false
            redEdge = false
            readUntil = -1
            waves.clear()
            echoes.clear()
            afterimages.forEach { it.close() }
            afterimages.clear()
            applyParts()
            postureBar.close()
            stopAnimation(UNARMED)
            at.world.playSound(at, Sound.ITEM_SHIELD_BREAK, org.bukkit.SoundCategory.HOSTILE, 1.2f, 1.4f)
        }
        // 刀を地に突き立てる
        if (deathAge == 14) AlphaFx.katanaStuck(at.clone().add(Facing.forward(entity).multiply(0.5)))
        if (deathAge == 26) at.world.playSound(at, Sound.BLOCK_GRAVEL_STEP, org.bukkit.SoundCategory.HOSTILE, 1.0f, 0.6f)
        if (deathAge in 30..60 && deathAge % 3 == 0) AlphaFx.petals(at.clone().add(0.0, 1.2, 0.0), 4, 0.5)
        if (deathAge == 60) AlphaFx.deathBurst(at)
    }

    override fun onDispose() {
        katana?.close()
        katana = null
        waves.clear()
        afterimages.forEach { it.close() }
        afterimages.clear()
        echoes.clear()
        postureBar.close()
    }

    // ===== 技の合間: 小刻みなステップと急接近 =====

    /** 足元が空いていたら落とす（AI を切っているので重力が効かない） */
    private fun settle() {
        val loc = entity.location
        val ground = Ground.groundY(loc.world, loc.x, loc.y + 0.5, loc.z, 6)
        if (ground < loc.y - 0.05) {
            loc.y = maxOf(ground, loc.y - 0.6)
            entity.teleport(loc)
        }
    }

    private fun footwork() {
        if (dashActive) {
            dashTick()
            return
        }
        if (stepLeft > 0) {
            stepTick()
            return
        }
        val t = mainTarget()
        footTarget = t
        if (t != null) Facing.faceTarget(this, t)
        if (pause > 0) {
            pause--
            return
        }
        // 遠い: 残像を引いて一気に詰める
        if (t != null && !isDisarmed && dashCooldownLeft <= 0) {
            val d = Math.hypot(t.location.x - entity.location.x, t.location.z - entity.location.z)
            if (d > dashInDistance && Random.nextDouble() < dashInChance) {
                startDash()
                return
            }
        }
        val dir = chooseStep(t)
        if (dir == null) {
            pause = 6
            return
        }
        val distance = Random.nextDouble(stepMin, stepMax + 1e-6)
        stepVec = dir.clone().multiply(distance / stepTicks)
        stepLeft = stepTicks
        playOnce(stepAnimation(dir))
        AlphaFx.step(entity)
        pause = Random.nextInt(pauseMin, pauseMax + 1)
        stepTick()
    }

    private fun stepTick() {
        val from = entity.location
        val to = Ground.step(from.clone().add(stepVec))
        if (to == null) {
            stepLeft = 0
            return
        }
        val t = footTarget?.takeIf { TargetFinder.isValidTarget(this, it) }
        to.yaw = t?.let { Facing.horizontalDir(entity, it) }?.let { Facing.yawOf(it) } ?: from.yaw
        to.pitch = 0f
        entity.teleport(to)
        stepLeft--
        AlphaFx.stepDust(from)
    }

    private fun startDash() {
        dashLeft = dashInMaxTicks
        dashActive = true
        dashCooldownLeft = dashInCooldown
        playLoop(DASH, lerpTicks = 1)
        AlphaFx.dashStart(entity.location)
        dashTick()
    }

    private fun dashTick() {
        val t = footTarget?.takeIf { TargetFinder.isValidTarget(this, it) }
        val from = entity.location
        if (t == null) return endDash()
        val v = Vector(t.location.x - from.x, 0.0, t.location.z - from.z)
        val d = v.length()
        if (d <= dashInStop) return endDash()
        val dir = v.multiply(1 / d)
        val to = Ground.step(from.clone().add(dir.clone().multiply(minOf(dashInSpeed, d - dashInStop + 0.2)))) ?: return endDash()
        to.yaw = Facing.yawOf(dir)
        to.pitch = 0f
        entity.teleport(to)
        if (dashLeft % 2 == 0) dashAfterimage()
        AlphaFx.dashTrail(from)
        if (--dashLeft <= 0) endDash()
    }

    private fun endDash() {
        if (!dashActive) return
        dashActive = false
        dashLeft = 0
        stopAnimation(DASH)
    }

    /** 次のステップの向き。跳べる所がなければ null */
    private fun chooseStep(t: LivingEntity?): Vector? {
        val from = entity.location
        if (t == null) {
            val back = Vector(home.x - from.x, 0.0, home.z - from.z)
            if (home.world != from.world || back.length() < 3.0) return null
            return pickDir(back.normalize(), stepMax)
        }
        val to = Vector(t.location.x - from.x, 0.0, t.location.z - from.z)
        val dist = to.length()
        if (dist < 1e-3) return pickDir(Facing.forward(entity).rotateAroundY(Math.PI * 0.75), stepMax)
        val fwd = to.multiply(1 / dist)
        val side = Vector(-fwd.z, 0.0, fwd.x)
        val wanted = when {
            dist > closeInDistance -> {
                zigSign = -zigSign
                fwd.clone().rotateAroundY(Math.toRadians(zigSign * Random.nextDouble(15.0, 35.0)))
            }
            dist < backOffDistance -> fwd.clone().multiply(-1).rotateAroundY(Math.toRadians(Random.nextDouble(-45.0, 45.0)))
            else -> {
                if (Random.nextDouble() < 0.35) strafeSign = -strafeSign
                val inOut = ((dist - preferredDistance) / preferredDistance).coerceIn(-0.7, 0.7)
                side.clone().multiply(strafeSign).add(fwd.clone().multiply(inOut * 1.5)).normalize()
            }
        }
        return pickDir(wanted, stepMax)
    }

    private fun pickDir(preferred: Vector, distance: Double): Vector? {
        val pref = preferred.clone().setY(0).let { if (it.lengthSquared() < 1e-6) Facing.forward(entity) else it.normalize() }
        val from = entity.location
        val pull = homePull()
        var best: Vector? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (i in 0 until 16) {
            val dir = pref.clone().rotateAroundY(Math.PI * 2 * i / 16)
            val free = Ground.freeLength(from, dir, distance)
            if (free < 0.5) continue
            val score = free / distance * 3.0 + dir.dot(pref) * 1.5 + dir.dot(pull) * 1.5
            if (score > bestScore) {
                bestScore = score
                best = dir
            }
        }
        return best
    }

    private fun homePull(): Vector {
        val from = entity.location
        if (home.world != from.world) return Vector()
        val v = Vector(home.x - from.x, 0.0, home.z - from.z)
        val dist = v.length()
        if (dist <= homeRadius || dist < 1e-3) return Vector()
        return v.multiply(((dist - homeRadius) / homeRadius).coerceAtMost(1.5) / dist)
    }

    private fun stepAnimation(dir: Vector): String {
        val face = footTarget?.let { Facing.horizontalDir(entity, it) } ?: Facing.forward(entity)
        val right = Vector(-face.z, 0.0, face.x)
        val f = dir.dot(face)
        val r = dir.dot(right)
        return if (abs(r) >= abs(f)) (if (r > 0) STEP_RIGHT else STEP_LEFT) else (if (f > 0) STEP_FRONT else STEP_BACK)
    }

    // ===== 見た目 =====

    private fun chest(): Location = entity.location.add(0.0, entity.height * 0.6, 0.0)

    /** ボーンの表示を今の状態に合わせる（変わったものだけ送る） */
    private fun applyParts(force: Boolean = false) {
        val want = mapOf(
            KATANA_BONE to (!isSheathed && !katanaAway),
            SAYA_HILT_BONE to isSheathed,
            EYES to isRaging,
            READ to (readUntil >= age),
            EDGE to (whiteEdge && !isSheathed && !katanaAway),
            RED_EDGE to (redEdge && !isSheathed && !katanaAway),
        )
        for ((name, visible) in want) {
            if (!force && shownParts[name] == visible) continue
            shownParts[name] = visible
            setPartVisible(name, visible)
        }
    }

    /** 攻撃した相手（飛び道具なら撃った人、TNT なら火を付けた人） */
    private fun attackerOf(damager: Entity): Entity = when (damager) {
        is Projectile -> damager.shooter as? Entity ?: damager
        is TNTPrimed -> damager.source ?: damager
        else -> damager
    }

    companion object {
        const val NORMAL = "normal"
        const val RAGE = "rage"
        const val FINAL = "final"

        /** モデルのルート */
        const val ROOT_BONE = "alpha"
        const val KATANA_BONE = "katana"
        const val BLADE_BONE = "blade"
        const val SAYA_HILT_BONE = "saya_hilt"
        /** 光るボーン（glow_ を除いた名前） */
        const val EYES = "eyes"
        const val READ = "read"
        const val EDGE = "edge"
        const val RED_EDGE = "redge"

        // アニメ
        const val STANCE = "stance"
        const val UNARMED = "unarmed"
        const val DASH = "dash"
        const val STEP_LEFT = "step_left"
        const val STEP_RIGHT = "step_right"
        const val STEP_FRONT = "step_front"
        const val STEP_BACK = "step_back"

        // 技ID（設定ファイルの skills.<ID>）
        const val COMBO = "combo"
        const val COMBO_RAGE = "combo_rage"
        val PIECES = listOf("slash_a", "slash_b", "sweep", "thrust", "rising", "feint")
        const val FLASH_THRUST = "flash_thrust"
        const val POMMEL_COMBO = "pommel_combo"
        const val POMMEL = "pommel"
        const val POMMEL_FOLLOW = "pommel_follow"
        const val THRUST_RED = "thrust_red"
        const val SWEEP_RED = "sweep_red"
        const val IAI = "iai"
        const val IAI_COUNTER = "iai_counter"
        const val IAI_DRAW = "iai_draw"
        const val WAVE_LOW = "wave_low"
        const val WAVE_HIGH = "wave_high"
        const val WAVE_DOUBLE = "wave_double"
        const val THROW = "throw"
        const val KICK = "kick"
        const val PALM = "palm"
        const val RETRIEVE = "retrieve"
        const val GUARD_JAB = "guard_jab"
        const val BROKEN = "broken"
        const val OUGI = "ougi"
        const val OUGI_DRAW = "ougi_draw"
        const val SPAWN_INTRO = "spawn_intro"
        const val RAGE_SHIFT = "rage_shift"
        const val CHIBURI = "chiburi"

        /** 残像の色（急接近 = 空色 / 本気 = 薄紅） */
        const val TINT_SKY = 0x9FD8F4
        const val TINT_RAGE = 0xFF8FA8
        private const val MAX_AFTERIMAGES = 12

        private val HURT = listOf(SoundCue(0, Sound.ENTITY_PLAYER_HURT, 0.9f, 1.5f))

        /** アニメどうしの移り変わりの tick（build_alpha.py の BLEND と同じ値にする） */
        const val BLEND_TICKS = 3

        /** この技の途中で弾いても、後にジャブを続けない（演出・崩れ・奥義） */
        private val NO_JAB_AFTER = setOf(SPAWN_INTRO, RAGE_SHIFT, CHIBURI, BROKEN, OUGI, OUGI_DRAW)
        /** 頭が短く、削らずにすぐ移る動き（build_alpha.py の QUICK と同じ） */
        val QUICK_ANIMATIONS = setOf(STEP_LEFT, STEP_RIGHT, STEP_FRONT, STEP_BACK, GUARD_JAB, "catch", "iai_counter")
    }
}
