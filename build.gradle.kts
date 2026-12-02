import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Properties
import java.util.UUID

plugins {
    // IntelliJ 2025.3 同梱の Kotlin(2.3.x) が読めるのは 2.4 までなので、2.5 系にはしない
    kotlin("jvm") version "2.4.21"
    id("com.gradleup.shadow") version "9.6.1"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

// BetterModel のバージョン（run/plugins に置く jar と揃える）
val betterModelVersion = "3.6.0"

// ---- テストサーバー（./gradlew runServer）の設定。prepareTestServer が起動前に毎回入れる ----

// ホワイトリストと OP に入れる人（名前 → UUID）。友達を呼ぶときはここに足す
val testServerPlayers = mapOf(
    "east_company" to "ba70a6e4-357e-4f17-a382-3f0881685e89",
    "Amazon_PRI" to "67e092e5-03ed-48ed-beb0-c2e76695f5f6",
)

// server.properties で上書きするキー（level-type はワールドを作り直したときだけ効く）
val testServerProperties = mapOf(
    "white-list" to "true",
    "enforce-whitelist" to "true",
    "level-type" to "minecraft\\:flat",
    "spawn-protection" to "0",
    "allow-flight" to "true",
    // 動いているサーバーへ updateTestServer が命令を送るため（パスワードは prepareTestServer が初回に作る）
    "enable-rcon" to "true",
    "rcon.port" to "25575",
    "broadcast-rcon-to-ops" to "false",
)

// ワールドにかけるゲームルール（サーバーの起動・/reload のたびにかかる）
val testServerGameRules = mapOf(
    "spawn_mobs" to "false",
    "spawn_monsters" to "false",
    "spawn_patrols" to "false",
    "spawn_phantoms" to "false",
    "spawn_wandering_traders" to "false",
    "spawn_wardens" to "false",
    "advance_time" to "false",
    "advance_weather" to "false",
    "mob_griefing" to "false",
)

// データパックの形式（サーバー jar の version.json の pack_version.data_major。Minecraft を上げたら合わせる）
val testServerDataFormat = 121

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.3.build.+")
    // BetterModel（サーバー側に導入済みのものを使うので jar には同梱しない）
    compileOnly("io.github.toxicity188:bettermodel-bukkit-api:$betterModelVersion")
    implementation("org.jetbrains.kotlin:kotlin-stdlib-jdk8")
}

kotlin {
    jvmToolchain(25)
}

tasks {
    build {
        dependsOn(shadowJar)
        // テストサーバーが動いていれば、ビルドのあとにそのまま更新する（動いていなければ何もしない）
        finalizedBy("updateTestServer")
    }

    // テストサーバー（run/）の設定を、起動の前に毎回そろえる。
    // run/ を消して作り直しても、ホワイトリスト・OP・スーパーフラット・モブが湧かない、が入った状態で始まる
    val prepareTestServer = register("prepareTestServer") {
        group = "run paper"
        description = "テストサーバーの設定（ホワイトリスト・OP・スーパーフラット・ゲームルール）を入れる"
        val runDir = layout.projectDirectory.dir("run").asFile
        val players = testServerPlayers
        val properties = testServerProperties
        val gameRules = testServerGameRules
        val dataFormat = testServerDataFormat
        doLast {
            runDir.mkdirs()
            runDir.resolve("eula.txt").writeText("eula=true\n")

            // server.properties: 決めたキーだけ書き換え、ほかの行はそのまま残す
            val propsFile = runDir.resolve("server.properties")
            val lines = if (propsFile.exists()) propsFile.readLines().toMutableList() else mutableListOf()
            for ((key, value) in properties) {
                val index = lines.indexOfFirst { it.substringBefore('=').trim() == key }
                if (index >= 0) lines[index] = "$key=$value" else lines += "$key=$value"
            }
            // RCON のパスワード: 空なら作る（run/ は git に入らないので、ここに置いたままでよい）
            val passIndex = lines.indexOfFirst { it.substringBefore('=').trim() == "rcon.password" }
            if (passIndex < 0 || lines[passIndex].substringAfter('=').isBlank()) {
                val line = "rcon.password=" + UUID.randomUUID().toString().replace("-", "")
                if (passIndex >= 0) lines[passIndex] = line else lines += line
            }
            propsFile.writeText(lines.joinToString("\n", postfix = "\n"))

            // ホワイトリストと OP（どちらも上の testServerPlayers の全員）
            fun entries(op: Boolean) = players.entries.joinToString(",\n", "[\n", "\n]\n") { (name, uuid) ->
                if (op) "  {\"uuid\": \"$uuid\", \"name\": \"$name\", \"level\": 4, \"bypassesPlayerLimit\": true}"
                else "  {\"uuid\": \"$uuid\", \"name\": \"$name\"}"
            }
            runDir.resolve("whitelist.json").writeText(entries(op = false))
            runDir.resolve("ops.json").writeText(entries(op = true))

            // ゲームルールは、ワールドに入れるデータパックの load 関数で毎回かける
            val pack = runDir.resolve("world/datapacks/eastboss_dev")
            pack.resolve("data/eastboss_dev/function").mkdirs()
            pack.resolve("data/minecraft/tags/function").mkdirs()
            pack.resolve("pack.mcmeta").writeText(
                "{\"pack\": {\"description\": \"EastBossPlugin のテストサーバー用\", \"min_format\": $dataFormat, \"max_format\": $dataFormat}}\n"
            )
            pack.resolve("data/minecraft/tags/function/load.json").writeText("{\"values\": [\"eastboss_dev:setup\"]}\n")
            pack.resolve("data/eastboss_dev/function/setup.mcfunction").writeText(
                gameRules.entries.joinToString("\n", postfix = "\n") { (rule, value) -> "gamerule $rule $value" }
            )
        }
    }

    // 動いているテストサーバーを、止めずに今のビルドへ入れ替える（./gradlew build の後に自動で動く。単体でも動かせる）
    //   1. /bukkit:reload confirm（プラグインを読み直す。BetterModel もモデルを読み直して build.zip を作り直す）
    //   2. BetterModel の build.zip が書き終わるのを待って、ResourcePackFlow の addons へコピー
    //   3. /resourcepack apply @a true（全員にリソースパックを送り直す）
    // 命令は RCON で送る（server.properties の enable-rcon。prepareTestServer が入れる）。サーバーが動いていなければ何もしない
    register("updateTestServer") {
        group = "run paper"
        description = "動いているテストサーバーへプラグインとリソースパックの更新を入れる"
        dependsOn(shadowJar)
        mustRunAfter("build")
        val runDir = layout.projectDirectory.dir("run").asFile
        doLast {
            val props = Properties()
            runDir.resolve("server.properties").takeIf { it.exists() }?.reader(Charsets.UTF_8)?.use { props.load(it) }
            if (props.getProperty("enable-rcon") != "true" || props.getProperty("rcon.password").isNullOrBlank()) {
                logger.lifecycle("テストサーバーの RCON が有効になっていないので、更新を飛ばします（一度 runServer で起動し直すと有効になります）")
                return@doLast
            }
            val port = props.getProperty("rcon.port")?.toIntOrNull() ?: 25575
            val password = props.getProperty("rcon.password")

            // RCON（Source RCON の決まり）: 長さ・ID・種類・本文・0x00 0x00。命令ごとにつなぎ直す
            fun rcon(command: String, timeoutMs: Int): String {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), 1000)
                    socket.soTimeout = timeoutMs
                    val out = DataOutputStream(socket.getOutputStream())
                    val input = DataInputStream(socket.getInputStream())
                    fun send(id: Int, type: Int, body: String) {
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        val buf = ByteBuffer.allocate(14 + bytes.size).order(ByteOrder.LITTLE_ENDIAN)
                        buf.putInt(10 + bytes.size).putInt(id).putInt(type).put(bytes).put(0.toByte()).put(0.toByte())
                        out.write(buf.array())
                        out.flush()
                    }
                    fun receive(): Pair<Int, String> {
                        val head = ByteArray(4).also { input.readFully(it) }
                        val length = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN).int
                        val rest = ByteArray(length).also { input.readFully(it) }
                        val id = ByteBuffer.wrap(rest).order(ByteOrder.LITTLE_ENDIAN).int
                        return id to String(rest, 8, (length - 10).coerceAtLeast(0), Charsets.UTF_8)
                    }
                    send(1, 3, password)
                    if (receive().first == -1) throw GradleException("RCON のパスワードが違います（run/server.properties の rcon.password）")
                    send(2, 2, command)
                    return receive().second
                }
            }
            fun show(text: String) = text.replace(Regex("§."), "").trim().takeIf { it.isNotEmpty() }?.let { logger.lifecycle(it) }

            // サーバーが動いているか
            try {
                rcon("list", 3000)
            } catch (e: IOException) {
                logger.lifecycle("テストサーバーが動いていない（または RCON がまだ無効）ので、更新を飛ばします")
                return@doLast
            }

            val buildZip = runDir.resolve("plugins/BetterModel/build.zip")
            val addon = runDir.resolve("plugins/ResourcePackFlow/addons/build.zip")
            val zipBefore = buildZip.lastModified()
            val log = runDir.resolve("logs/latest.log")
            val logBefore = log.length()

            logger.lifecycle("プラグインを読み直しています（/bukkit:reload confirm）…")
            show(rcon("bukkit:reload confirm", 180_000))

            // /reload の後に EastBossPlugin が /bettermodel reload を流す（BetterModelAutoReload）。
            // その終わりにログへ出る「Reload completed」を待つ（中身が同じなら zip は書き直されない＝Zipping is skipped）
            logger.lifecycle("BetterModel がリソースパックを作り直すのを待っています…")
            fun newLog(): String {
                if (log.length() <= logBefore) return ""
                RandomAccessFile(log, "r").use { f ->
                    f.seek(logBefore)
                    val bytes = ByteArray((f.length() - logBefore).toInt())
                    f.readFully(bytes)
                    return String(bytes, Charsets.UTF_8)
                }
            }
            val deadline = System.currentTimeMillis() + 120_000
            var finished = false
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(500)
                if ("Reload completed" in newLog()) {
                    finished = true
                    break
                }
            }
            if (!finished) logger.warn("BetterModel の読み直しが終わったのを確かめられませんでした。今ある build.zip を使います")
            // 書き直したときは、書き終わる（大きさが変わらなくなる）まで少し待つ
            if (buildZip.lastModified() > zipBefore) {
                var size = -1L
                while (buildZip.length() != size) {
                    size = buildZip.length()
                    Thread.sleep(500)
                }
            } else if (finished) logger.lifecycle("リソースパックの中身は変わっていません")

            addon.parentFile.mkdirs()
            buildZip.copyTo(addon, overwrite = true)
            logger.lifecycle("build.zip を ResourcePackFlow の addons へコピーしました")

            show(rcon("resourcepack apply @a true", 30_000))
            logger.lifecycle("テストサーバーの更新が終わりました")
        }
    }

    runServer {
        dependsOn(prepareTestServer)
        // Configure the Minecraft version for our task.
        // This is the only required configuration besides applying the plugin.
        // Your plugin's jar (or shadowJar if present) will be used automatically.
        minecraftVersion("26.3")
        jvmArgs("-Xms2G", "-Xmx2G")
        // run-paper が実行時に Task.project を参照するので、configuration cache（gradle.properties で有効）に対応していない。
        // このタスクだけ対応外として扱い、runServer のときはキャッシュを使わずに動かす
        notCompatibleWithConfigurationCache("run-paper の runServer が実行時に Task.project を参照するため")
        // BetterModel は run/plugins に Paper 版の jar を手動で置く
        // （downloadPlugins の modrinth 指定だと Spigot 版が落ちてきて起動しないため使わない）
    }

    processResources {
        val props = mapOf("version" to version)
        filesMatching("paper-plugin.yml") {
            expand(props)
        }
    }
}
