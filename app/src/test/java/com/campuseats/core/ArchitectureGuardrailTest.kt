package com.campuseats.core

import com.campuseats.storage.ChannelPlatform
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.util.Base64

/**
 * Fast, deterministic JVM guardrails catching mechanical codebase violations.
 */
class ArchitectureGuardrailTest {

    private fun resolveAppDir(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        val direct = File(cwd, "src/main/java")
        if (direct.isDirectory) return cwd
        val nested = File(cwd, "app/src/main/java")
        if (nested.isDirectory) return File(cwd, "app")
        error("Unable to locate :app module directory from user.dir=${cwd.absolutePath}")
    }

    @Test
    fun productionCode_doesNotBypassInjectedClock() {
        val appDir = resolveAppDir()
        val mainJavaDir = File(appDir, "src/main/java")
        val forbidden = Regex(
            """\b(System\.currentTimeMillis|Instant\.now|LocalDate\.now|LocalDateTime\.now|ZonedDateTime\.now)\s*\(""",
        )

        val violations = mutableListOf<String>()
        mainJavaDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val rel = file.relativeTo(mainJavaDir).invariantSeparatorsPath
                if (rel == "com/campuseats/core/Clock.kt") return@forEach
                file.readLines().forEachIndexed { idx, line ->
                    val code = line.substringBefore("//")
                    if (forbidden.containsMatchIn(code)) {
                        violations += "$rel:${idx + 1}: ${line.trim()}"
                    }
                }
            }

        assertWithMessage(
            "Production code outside core/Clock.kt must use injected Clock instead of wall-clock APIs:\n" +
                violations.joinToString("\n"),
        ).that(violations).isEmpty()
    }

    @Test
    fun roomDatabaseVersion_matchesExportedSchemaJson() {
        val appDir = resolveAppDir()
        val dbFile = File(appDir, "src/main/java/com/campuseats/storage/db/CampusEatsDatabase.kt")
        assertThat(dbFile.isFile).isTrue()

        val source = dbFile.readText()
        val versionMatch = Regex("""\bversion\s*=\s*(\d+)""").find(source)
        assertWithMessage("Could not parse @Database(version = ...) in ${dbFile.name}")
            .that(versionMatch)
            .isNotNull()
        val declaredVersion = versionMatch!!.groupValues[1].toInt()

        val schemaDir = File(appDir, "schemas/com.campuseats.storage.db.CampusEatsDatabase")
        assertWithMessage("Room schema export directory missing: ${schemaDir.path}")
            .that(schemaDir.isDirectory)
            .isTrue()

        val exportedVersions = schemaDir.listFiles()
            .orEmpty()
            .mapNotNull { it.name.removeSuffix(".json").takeIf { n -> it.extension == "json" }?.toIntOrNull() }
            .sorted()

        assertWithMessage(
            "Expected exported Room schema ${declaredVersion}.json in ${schemaDir.path}, found: $exportedVersions",
        ).that(exportedVersions).contains(declaredVersion)

        assertWithMessage(
            "Exported Room schemas contain a version newer than declared @Database(version = $declaredVersion): $exportedVersions",
        ).that(exportedVersions.maxOrNull()).isEqualTo(declaredVersion)
    }

    @Test
    fun productionCode_containsNoHardcodedSecretKeys() {
        val appDir = resolveAppDir()
        val mainJavaDir = File(appDir, "src/main/java")
        val secretPattern = Regex("""\bsk-[A-Za-z0-9_-]{20,}\b""")

        val violations = mutableListOf<String>()
        mainJavaDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val rel = file.relativeTo(mainJavaDir).invariantSeparatorsPath
                file.readLines().forEachIndexed { idx, line ->
                    if (secretPattern.containsMatchIn(line)) {
                        violations += "$rel:${idx + 1}"
                    }
                }
            }

        assertWithMessage("Potential hardcoded secret key found in production source: $violations")
            .that(violations)
            .isEmpty()
    }

    @Test
    fun productionCode_containsNoEphemeralTicketOrSessionComments() {
        val appDir = resolveAppDir()
        val mainJavaDir = File(appDir, "src/main/java")
        val forbidden = Regex(
            """(?i)\b(?:tickets?|spec|pr|issue)\s*#\d+\b|\buser\s+story\s+\d+\b|先以空实现占位|will be bound here|placeholder for""",
        )

        val violations = mutableListOf<String>()
        mainJavaDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val rel = file.relativeTo(mainJavaDir).invariantSeparatorsPath
                file.readLines().forEachIndexed { idx, line ->
                    val trimmed = line.trim()
                    val commentSegment = when {
                        trimmed.startsWith("//") || trimmed.startsWith("/*") || trimmed.startsWith("*") -> trimmed
                        "//" in line -> line.substringAfter("//")
                        else -> ""
                    }
                    if (commentSegment.isNotEmpty() && forbidden.containsMatchIn(commentSegment)) {
                        violations += "$rel:${idx + 1}: ${trimmed}"
                    }
                }
            }

        assertWithMessage(
            "Production comments must not contain ephemeral ticket/spec/session references (keep permanent ADR/GLOSSARY pointers only):\n" +
                violations.joinToString("\n"),
        ).that(violations).isEmpty()
    }

    @Test
    fun androidManifest_declaresQueryVisibilityForEveryLaunchTarget() {
        val appDir = resolveAppDir()
        val manifest = File(appDir, "src/main/AndroidManifest.xml")
        assertWithMessage("AndroidManifest.xml not found at ${manifest.path}").that(manifest.isFile).isTrue()

        val source = manifest.readText()

        val declaredSchemes = Regex("""android:scheme="([^"]+)"""")
            .findAll(source)
            .map { it.groupValues[1].lowercase() }
            .toSet()
        assertWithMessage(
            "Android 11+ <queries> must declare schemes ${PlatformSchemes.QUERY_SCHEMES} so " +
                "resolveActivity can detect installed checkout apps; declared: $declaredSchemes",
        ).that(declaredSchemes).containsAtLeastElementsIn(PlatformSchemes.QUERY_SCHEMES)

        val declaredPackages = Regex("""<package\s+android:name="([^"]+)"""")
            .findAll(source)
            .map { it.groupValues[1] }
            .toSet()
        val launchPackages = ChannelPlatform.entries.mapNotNull { it.targetPackage }.toSet()
        assertWithMessage(
            "Every 渠道入口 platform target package must be visible in <queries>; missing: " +
                (launchPackages - declaredPackages),
        ).that(declaredPackages).containsAtLeastElementsIn(launchPackages)
    }

    @Test
    fun productionCode_centralizesPlatformPackagesAndSchemes() {
        val appDir = resolveAppDir()
        val mainJavaDir = File(appDir, "src/main/java")
        val allowedOwner = "com/campuseats/core/PlatformLaunchSpecs.kt"
        val forbidden = Regex(
            """(?i)"(?:com\.tencent\.mm|com\.tencent\.wework|com\.sankuai\.meituan|com\.taobao\.taobao|com\.koudai\.weidian\.buyer|(?:imeituan|meituanwaimai|tbopen|taobao|weidian|weixin)://[^"]*)"""",
        )

        val violations = mutableListOf<String>()
        mainJavaDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val rel = file.relativeTo(mainJavaDir).invariantSeparatorsPath
                if (rel == allowedOwner) return@forEach
                file.readLines().forEachIndexed { idx, line ->
                    val code = line.substringBefore("//")
                    if (forbidden.containsMatchIn(code)) {
                        violations += "$rel:${idx + 1}: ${line.trim()}"
                    }
                }
            }

        assertWithMessage(
            "Third-party package names and deep-link URI schemes must be defined once in $allowedOwner:\n" +
                violations.joinToString("\n"),
        ).that(violations).isEmpty()
    }

    @Test
    fun composeUi_keepsHardcodedColorsInsideThemePackage() {
        val appDir = resolveAppDir()
        val uiDir = File(appDir, "src/main/java/com/campuseats/ui")
        assertThat(uiDir.isDirectory).isTrue()
        // 字面色值会绕过深浅色方案；主题包之外只引用 colorScheme / 语义色令牌。
        val forbidden = Regex(
            """\bColor\s*\(\s*0x|\bColor\.(?:White|Black|Gray|LightGray|DarkGray|Red|Green|Blue|Yellow|Cyan|Magenta)\b""",
        )

        val violations = mutableListOf<String>()
        uiDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val rel = file.relativeTo(uiDir).invariantSeparatorsPath
                if (rel.startsWith("theme/")) return@forEach
                file.readLines().forEachIndexed { idx, line ->
                    val code = line.substringBefore("//")
                    if (forbidden.containsMatchIn(code)) {
                        violations += "com/campuseats/ui/$rel:${idx + 1}: ${line.trim()}"
                    }
                }
            }

        assertWithMessage(
            "Compose UI outside com/campuseats/ui/theme must not hardcode colors " +
                "(use MaterialTheme.colorScheme or LocalSemanticColors so light and dark both work):\n" +
                violations.joinToString("\n"),
        ).that(violations).isEmpty()
    }

    @Test
    fun composeTests_referenceOnlyExistingLiteralTestTags() {
        val appDir = resolveAppDir()
        val mainJavaDir = File(appDir, "src/main/java")
        val testJavaDir = File(appDir, "src/test/java")

        val declaredCallPattern = Regex("""\btestTag\s*\(\s*"([^"]+)"\s*\)""")
        val declaredParamPattern = Regex("""\b(?:testTag|tag)\s*=\s*"([^"]+)"\b?""")
        val interpolationPattern = Regex("""\$\{[^}]+}|\$[A-Za-z_][A-Za-z0-9_]*""")

        val declaredLiterals = mutableSetOf<String>()
        val declaredTemplates = mutableListOf<Regex>()

        fun registerDeclared(raw: String) {
            if ('$' !in raw) {
                declaredLiterals += raw
            } else {
                val pattern = buildString {
                    append('^')
                    var last = 0
                    interpolationPattern.findAll(raw).forEach { m ->
                        append(Regex.escape(raw.substring(last, m.range.first)))
                        append("""[^"]+""")
                        last = m.range.last + 1
                    }
                    append(Regex.escape(raw.substring(last)))
                    append('$')
                }
                declaredTemplates += Regex(pattern)
            }
        }

        mainJavaDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val text = file.readText()
                declaredCallPattern.findAll(text).forEach { registerDeclared(it.groupValues[1]) }
                declaredParamPattern.findAll(text).forEach { registerDeclared(it.groupValues[1]) }
            }

        val usedTagPattern = Regex("""\b(?:onNodeWithTag|onAllNodesWithTag|hasTestTag)\s*\(\s*"([^"$]+)"\s*[,)]""")
        val dangling = mutableListOf<String>()
        testJavaDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val rel = file.relativeTo(testJavaDir).invariantSeparatorsPath
                if (rel == "com/campuseats/core/ArchitectureGuardrailTest.kt") return@forEach
                file.readLines().forEachIndexed { idx, line ->
                    val code = line.substringBefore("//")
                    usedTagPattern.findAll(code).forEach { match ->
                        val tag = match.groupValues[1]
                        val matched = tag in declaredLiterals || declaredTemplates.any { it.matches(tag) }
                        if (!matched) {
                            dangling += "$rel:${idx + 1}: \"$tag\""
                        }
                    }
                }
            }

        assertWithMessage(
            "Compose tests reference testTag literals not declared in src/main/java:\n" +
                dangling.joinToString("\n"),
        ).that(dangling).isEmpty()
    }

    @Test
    fun embeddedVisionProbeImage_isDecodablePngOfUsableSize() {
        val appDir = resolveAppDir()
        val probeFile = File(appDir, "src/main/java/com/campuseats/core/ModelSettingsProbe.kt")
        assertWithMessage("ModelSettingsProbe.kt not found at ${probeFile.path}").that(probeFile.isFile).isTrue()
        val source = probeFile.readText()

        val declaration = Regex(
            """PROBE_IMAGE_DATA_URL\s*=\s*((?:"[^"]*"\s*\+?\s*)+)""",
        ).find(source)?.groupValues?.get(1)
        assertWithMessage("PROBE_IMAGE_DATA_URL declaration missing").that(declaration).isNotNull()
        val dataUrl = Regex("\"([^\"]*)\"").findAll(declaration!!)
            .joinToString(separator = "") { it.groupValues[1] }
        assertWithMessage("PROBE_IMAGE_DATA_URL must be a data:image/png;base64 URL")
            .that(dataUrl).startsWith("data:image/png;base64,")

        // 1×1 / 截断的 base64 会被真实模型判 invalid image，再经探测缓存放大成「不支持识图」。
        val decoded = runCatching {
            Base64.getDecoder().decode(dataUrl.removePrefix("data:image/png;base64,"))
        }.getOrElse { error ->
            throw AssertionError("PROBE_IMAGE_DATA_URL base64 is not decodable: ${error.message}")
        }

        val signature = decoded.take(8).map { it.toInt() and 0xFF }
        assertWithMessage("Probe image is too short to be a valid PNG (${decoded.size} bytes)")
            .that(decoded.size).isAtLeast(32)
        assertWithMessage("Probe image must start with the PNG signature")
            .that(signature).containsExactly(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).inOrder()
        assertWithMessage("Probe image must carry an IHDR chunk")
            .that(String(decoded, 12, 4, Charsets.US_ASCII)).isEqualTo("IHDR")
        // PNG IHDR: width / height 为紧随其后的两个大端 32 位整数。
        val width = ByteBuffer.wrap(decoded, 16, 4).int
        val height = ByteBuffer.wrap(decoded, 20, 4).int
        assertWithMessage("Probe image must be at least 16×16 to be accepted by vision models, got ${width}×$height")
            .that(width).isAtLeast(16)
        assertWithMessage("Probe image must be at least 16×16 to be accepted by vision models, got ${width}×$height")
            .that(height).isAtLeast(16)
        assertWithMessage("Probe image is truncated: IEND chunk missing")
            .that(String(decoded, decoded.size - 12, 12, Charsets.US_ASCII)).contains("IEND")
    }

    @Test
    fun visionUnsupportedMarkers_doNotUseBareWordsThatMisfire() {
        val appDir = resolveAppDir()
        val probeFile = File(appDir, "src/main/java/com/campuseats/core/ModelSettingsProbe.kt")
        assertWithMessage("ModelSettingsProbe.kt not found at ${probeFile.path}").that(probeFile.isFile).isTrue()
        val source = probeFile.readText()

        val block = source.substringAfter("VISION_UNSUPPORTED_MARKERS = listOf(", missingDelimiterValue = "")
        assertWithMessage("VISION_UNSUPPORTED_MARKERS declaration missing").that(block).isNotEmpty()
        val markers = Regex("\"([^\"]+)\"").findAll(block)
            .map { it.groupValues[1].trim().lowercase() }
            .toSet()
        assertWithMessage("VISION_UNSUPPORTED_MARKERS must contain at least one explicit phrase")
            .that(markers).isNotEmpty()

        // 裸词会在任意「图片描述 / 视觉能力说明」里命中，把可用模型误判成 NOT_SUPPORTED 并永久缓存。
        val bareWords = setOf(
            "image", "vision", "photo", "picture",
            "图片", "图像", "视觉", "识图",
        )
        assertWithMessage(
            "VISION_UNSUPPORTED_MARKERS must use explicit unsupported-capability phrases, " +
                "not bare words (bare words misfire on ordinary image text):\n" + (markers intersect bareWords),
        ).that(markers intersect bareWords).isEmpty()
    }

    @Test
    fun androidPortImplementations_haveDedicatedTestsUnlessGrandfathered() {
        val appDir = resolveAppDir()
        val mainJavaDir = File(appDir, "src/main/java")
        val testJavaDir = File(appDir, "src/test/java")
        val classPattern = Regex("""\bclass\s+(Android[A-Za-z0-9_]*Port)\b""")

        // Ratchet list for legacy Android*Port implementations without dedicated tests yet.
        // Only remove entries as tests are added; never add new Android*Port classes here.
        val grandfathered = setOf(
            "com/campuseats/capture/AndroidCaptureAlertPort",
            "com/campuseats/capture/AndroidMealPhotoPort",
            "com/campuseats/core/AndroidBatteryOptimizationPort",
            "com/campuseats/core/AndroidExternalLaunchPort",
            "com/campuseats/core/AndroidProvinceLocatorPort",
            "com/campuseats/reminder/AndroidCalendarPort",
            "com/campuseats/reminder/AndroidGroupBuyReminderPort",
            "com/campuseats/reminder/AndroidReminderPort",
        )

        val discovered = mutableSetOf<String>()
        mainJavaDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val packageDir = requireNotNull(file.parentFile).relativeTo(mainJavaDir).invariantSeparatorsPath
                file.readLines().forEach { line ->
                    val code = line.substringBefore("//")
                    classPattern.findAll(code).forEach { match ->
                        discovered += "$packageDir/${match.groupValues[1]}"
                    }
                }
            }

        val missingTests = mutableListOf<String>()
        val staleGrandfathered = mutableListOf<String>()

        discovered.sorted().forEach { portKey ->
            val testFile = File(testJavaDir, "${portKey}Test.kt")
            if (testFile.isFile) {
                if (portKey in grandfathered) {
                    staleGrandfathered += "$portKey (test now exists at ${portKey}Test.kt)"
                }
            } else if (portKey !in grandfathered) {
                missingTests += "$portKey -> expected app/src/test/java/${portKey}Test.kt"
            }
        }

        grandfathered.filter { it !in discovered }.sorted().forEach { removed ->
            staleGrandfathered += "$removed (class no longer exists)"
        }

        assertWithMessage(
            "New Android*Port implementations must have a dedicated Robolectric/JVM test file:\n" +
                missingTests.joinToString("\n"),
        ).that(missingTests).isEmpty()

        assertWithMessage(
            "Remove resolved or deleted entries from the Android*Port guardrail grandfather list:\n" +
                staleGrandfathered.joinToString("\n"),
        ).that(staleGrandfathered).isEmpty()
    }

    @Test
    fun rootShellScaffoldDoesNotConsumeSystemBarWindowInsets() {
        val appDir = resolveAppDir()
        val appFile = File(appDir, "src/main/java/com/campuseats/ui/CampusEatsApp.kt")
        assertWithMessage("CampusEatsApp.kt not found at ${appFile.path}").that(appFile.isFile).isTrue()
        val source = appFile.readText()

        // 根层外围 Scaffold（承载全局 SnackbarHost）必须显式声明零内容内边距；
        // 状态栏 / 导航栏避让交由各页面自身的 Scaffold / TopAppBar / 底部导航栏处理。
        // 若根层再次消费系统栏内边距，外层与内层会对同一状态栏高度重复叠加，造成顶栏双重留白。
        val scaffoldSegments = source.split("Scaffold(")
        val rootSegment = scaffoldSegments.firstOrNull { it.contains("snackbarHost =") }
        assertWithMessage("根层未找到承载全局 SnackbarHost 的外围 Scaffold").that(rootSegment).isNotNull()

        assertWithMessage(
            "根层外围 Scaffold 必须以 contentWindowInsets = WindowInsets(0.dp) 不消费系统栏内边距，" +
                "避免与各页面 Scaffold / TopAppBar 重复叠加状态栏留白",
        ).that(rootSegment).contains("contentWindowInsets = WindowInsets(0.dp)")
    }

    @Test
    fun navHost_declaresStaticRoutesBeforeShadowingParameterizedRoutes() {
        val appDir = resolveAppDir()
        val appFile = File(appDir, "src/main/java/com/campuseats/ui/CampusEatsApp.kt")
        assertThat(appFile.isFile).isTrue()
        val source = appFile.readText()

        val routeConstants = Regex("""\bconst\s+val\s+([A-Z0-9_]+)\s*=\s*"([^"]+)"""")
            .findAll(source)
            .associate { it.groupValues[1] to it.groupValues[2] }
        assertThat(routeConstants).isNotEmpty()

        val registeredRoutes = Regex("""\bcomposable\s*\(\s*(?:route\s*=\s*)?AppRoutes\.([A-Z0-9_]+)\b""")
            .findAll(source)
            .map { match ->
                val name = match.groupValues[1]
                val template = requireNotNull(routeConstants[name]) {
                    "AppRoutes.$name referenced in NavHost but not found as const val"
                }
                name to template
            }
            .toList()
        assertThat(registeredRoutes).isNotEmpty()

        fun pathSegments(template: String): List<String> =
            template.substringBefore('?').split('/').filter { it.isNotEmpty() }

        fun isParam(segment: String): Boolean = segment.startsWith("{") && segment.endsWith("}")

        val shadowed = mutableListOf<String>()
        for (i in registeredRoutes.indices) {
            val (earlierName, earlierTemplate) = registeredRoutes[i]
            val earlierSegments = pathSegments(earlierTemplate)
            for (j in i + 1 until registeredRoutes.size) {
                val (laterName, laterTemplate) = registeredRoutes[j]
                val laterSegments = pathSegments(laterTemplate)
                if (earlierSegments.size != laterSegments.size) continue

                val earlierMatchesLater = earlierSegments.zip(laterSegments).all { (e, l) ->
                    isParam(e) || e == l
                }
                val laterIsMoreSpecificOrSame = earlierSegments.zip(laterSegments).any { (e, l) ->
                    isParam(e) && !isParam(l)
                } || earlierSegments == laterSegments

                if (earlierMatchesLater && laterIsMoreSpecificOrSame) {
                    shadowed += "AppRoutes.$earlierName (\"$earlierTemplate\") declared before " +
                        "AppRoutes.$laterName (\"$laterTemplate\") silently shadows it"
                }
            }
        }

        assertWithMessage(
            "NavHost routes must declare static/more-specific paths before parameterized paths that match them:\n" +
                shadowed.joinToString("\n"),
        ).that(shadowed).isEmpty()
    }

    @Test
    fun daoUpserts_doNotReplaceForeignKeyParents() {
        val appDir = resolveAppDir()
        val dbDir = File(appDir, "src/main/java/com/campuseats/storage/db")
        assertWithMessage("DB DAO source dir missing: ${dbDir.path}").that(dbDir.isDirectory).isTrue()

        val fkPattern = Regex("""entity\s*=\s*([A-Za-z0-9_]+)::class""")
        val parentEntities = mutableSetOf<String>()

        data class AnnotationBlock(val line: Int, val text: String)

        // Ratchet 白名单：仅当某条 REPLACE 路径确实无法安全改造时在此登记；只减不增，每条必须注明原因。
        // 目前父表写入全部走「ABORT 插入 + @Update」或 @Upsert，无遗留豁免。
        val grandfathered = emptySet<String>()

        val violations = mutableListOf<String>()
        val files = dbDir.listFiles { it: File -> it.isFile && it.extension == "kt" }.orEmpty()

        for (file in files) {
            val rel = file.relativeTo(appDir).invariantSeparatorsPath
            val lines = file.readLines()

            // ForeignKey 常跨行书写，按整段文本提取被引用为父表的实体类名。
            fkPattern.findAll(file.readText()).forEach { parentEntities += it.groupValues[1] }

            val blocks = mutableListOf<AnnotationBlock>()
            var i = 0
            while (i < lines.size) {
                val code = lines[i].substringBefore("//").trim()
                if (code.startsWith("@")) {
                    var text = code
                    var balance = code.count { it == '(' } - code.count { it == ')' }
                    var j = i + 1
                    while (balance > 0 && j < lines.size) {
                        val next = lines[j].substringBefore("//").trim()
                        text += " " + next
                        balance += next.count { it == '(' } - next.count { it == ')' }
                        j++
                    }
                    blocks += AnnotationBlock(i, text)
                    i = j
                } else {
                    i++
                }
            }

            val pending = mutableListOf<String>()
            lines.forEachIndexed { idx, raw ->
                val code = raw.substringBefore("//").trim()
                blocks.firstOrNull { it.line == idx }?.let { pending += it.text }

                val funMatch = Regex("""\bfun\s+[A-Za-z0-9_]+""").find(code)
                if (funMatch != null) {
                    val methodName = Regex("""fun\s+([A-Za-z0-9_]+)""").find(code)!!.groupValues[1]
                    val insertBlock = pending.firstOrNull { it.startsWith("@Insert") }
                    if (insertBlock != null) {
                        val usesReplace = insertBlock.contains("OnConflictStrategy.REPLACE")
                        val safeStrategy = insertBlock.contains("ABORT") || insertBlock.contains("IGNORE")
                        if (usesReplace && !safeStrategy) {
                            val paramMatch = Regex("""fun\s+[A-Za-z0-9_]+\s*\(([^)]*)""").find(code)
                            val typeNames = paramMatch?.groupValues?.get(1).orEmpty()
                                .split(",")
                                .map { it.trim() }
                                .filter { it.contains(":") }
                                .map { entry ->
                                    val rawType = entry.substringAfter(":").trim()
                                    Regex("""List<(.+)>""").matchEntire(rawType)?.groupValues?.get(1) ?: rawType
                                }
                            if (typeNames.any { it in parentEntities }) {
                                violations += "$rel:$methodName"
                            }
                        }
                    }
                    pending.clear()
                } else if (code.isNotEmpty() && !code.startsWith("@") && !code.startsWith("*") && !code.startsWith("//")) {
                    pending.clear()
                }
            }
        }

        val unresolved = violations.filter { it !in grandfathered }
        assertWithMessage(
            "DAO @Insert(REPLACE) 不得写入外键父表（会先删父行触发级联清空子表）；" +
                "父表写入请用 ABORT 插入 + @Update 或 @Upsert:\n" +
                unresolved.joinToString("\n"),
        ).that(unresolved).isEmpty()

        val staleGrandfathered = grandfathered.filter { it !in violations }
        assertWithMessage("移除已不存在或已改造完成的护栏白名单条目:\n" + staleGrandfathered.joinToString("\n"))
            .that(staleGrandfathered).isEmpty()
    }

    @Test
    fun nestedScaffoldWithShowTopBar_mustDeclareContentWindowInsets() {
        val uiDir = File(resolveAppDir(), "src/main/java/com/campuseats/ui")
        val violations = mutableListOf<String>()
        uiDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val text = file.readText()
                if (Regex("""\bshowTopBar\s*:\s*Boolean\b""").containsMatchIn(text) &&
                    Regex("""\bScaffold\s*\(""").containsMatchIn(text) &&
                    !text.contains("contentWindowInsets")
                ) {
                    violations += file.relativeTo(uiDir).invariantSeparatorsPath
                }
            }
        assertWithMessage(
            "带 showTopBar 参数的嵌套 Scaffold 必须显式传入 contentWindowInsets（showTopBar=false 时传 WindowInsets(0,0,0,0)），" +
                "避免与外层 HomeScreen Scaffold 叠加双倍状态栏留白:\n" + violations.joinToString("\n"),
        ).that(violations).isEmpty()
    }

    @Test
    fun campusEatsApp_lineCountRatchet() {
        val appFile = File(resolveAppDir(), "src/main/java/com/campuseats/ui/CampusEatsApp.kt")
        val lineCount = appFile.readLines().size
        val maxLines = 3200
        assertWithMessage(
            "CampusEatsApp.kt 当前 $lineCount 行，超过棘轮上限 $maxLines 行；" +
                "新功能的状态编排与回调请提取到对应 ui/<feature>/ 协调器，不要继续内联膨胀根壳层。",
        ).that(lineCount).isAtMost(maxLines)
    }
}
