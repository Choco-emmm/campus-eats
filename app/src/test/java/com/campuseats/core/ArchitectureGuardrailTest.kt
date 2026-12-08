package com.campuseats.core

import com.campuseats.storage.ChannelPlatform
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Test
import java.io.File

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
}
