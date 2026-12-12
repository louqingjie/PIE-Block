package asia.pieblock.toolchain

import java.io.File
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** `toolchain_test.dart` 的 Kotlin 对拍：HEX/MAP 校验、指纹、缓存、Keil 与构建计划。 */
class ToolchainTest {
    private val validHex: String = TestSupport.validApplicationHex()

    @Test
    fun applicationHexValidationRequiresBothRegions() {
        val directory = TestSupport.tempDirectory("pieblock-hex-")
        try {
            val file = File(directory, "firmware.hex")
            file.writeText(validHex, Charsets.UTF_8)
            val result = IntelHexValidator.validateApplication(file.path)
            assertTrue(result.ok, result.message)
            val image = assertNotNull(result.image)
            assertEquals(0x01, image.bytes[0xFE0000L])
            assertEquals(0x02, image.bytes[0xFF0000L])

            file.writeText(validHex.replaceFirst("01FE", "01FF"), Charsets.UTF_8)
            assertFalse(IntelHexValidator.validateApplication(file.path).ok)
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun sdccLayoutRequiresResetVectorRegionsAndSymbols() {
        val directory = TestSupport.tempDirectory("pieblock-map-")
        try {
            val hex = File(directory, "firmware.hex")
            hex.writeText(validHex, Charsets.UTF_8)
            val map = File(directory, "firmware.map")
            map.writeText(TestSupport.validMap(), Charsets.UTF_8)
            assertTrue(
                IntelHexValidator.validateSdccLayout(hex.path, map.path).ok,
            )
            map.writeText(
                " HOME     00FF0000 00001001 =\n",
                Charsets.UTF_8,
            )
            val result = IntelHexValidator.validateSdccLayout(hex.path, map.path)
            assertFalse(result.ok)
            assertTrue(result.message.contains("HOME"), result.message)
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun mapWithGbkFilesLinkedSectionStillValidates() {
        val directory = TestSupport.tempDirectory("pieblock-map-gbk-")
        try {
            val hex = File(directory, "firmware.hex")
            hex.writeText(validHex, Charsets.UTF_8)
            val map = File(directory, "firmware.map")
            val prefix = TestSupport.validMap() + "\nFiles Linked\n"
            val bytes = ArrayList<Byte>()
            bytes.addAll(prefix.toByteArray(StandardCharsets.UTF_8).toList())
            bytes.addAll("C:\\Users\\".toByteArray(StandardCharsets.UTF_8).toList())
            // CP936 的「培训模板」：中文用户名/路径会让链接器写出这些非 UTF-8 字节。
            for (value in intArrayOf(0xC5, 0xE0, 0xD1, 0xB5, 0xC4, 0xA3, 0xB0, 0xE5)) {
                bytes.add(value.toByte())
            }
            bytes.addAll("\\output\\main.rel\n".toByteArray(StandardCharsets.UTF_8).toList())
            map.writeBytes(bytes.toByteArray())
            val result = IntelHexValidator.validateSdccLayout(hex.path, map.path)
            assertTrue(result.ok, result.message)
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun toolOutputTextToleratesNonUtf8Bytes() {
        val directory = TestSupport.tempDirectory("pieblock-tool-text-")
        try {
            val file = File(directory, "build.log")
            val prefix = "HOME 00FF0000\nC:\\Users\\"
            val suffix = "\\output\\main.rel\n"
            val bytes = ArrayList<Byte>()
            bytes.addAll(prefix.toByteArray(StandardCharsets.UTF_8).toList())
            for (value in intArrayOf(0xC5, 0xE0, 0xD1, 0xB5, 0xC4, 0xA3, 0xB0, 0xE5)) {
                bytes.add(value.toByte())
            }
            bytes.addAll(suffix.toByteArray(StandardCharsets.UTF_8).toList())
            file.writeBytes(bytes.toByteArray())
            val text = readToolOutputText(file.path)
            assertTrue(text.contains("HOME 00FF0000"), text)
            assertTrue(text.contains("main.rel"), text)
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun keilAllowsApplicationDataAfterVectorLimit() {
        val directory = TestSupport.tempDirectory("pieblock-keil-hex-")
        try {
            val content = validHex.trimEnd('\n') + "\n" +
                TestSupport.record(0, 0x2000, byteArrayOf(0xAA.toByte())) + "\n" +
                TestSupport.record(1, 0x0000, byteArrayOf()) + "\n"
            val hex = File(directory, "firmware.hex")
            hex.writeText(content, Charsets.UTF_8)
            assertTrue(IntelHexValidator.validateApplication(hex.path).ok)
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun firmwareContentHashTracksSourcesAndSkipsBuildDirectories() {
        val directory = TestSupport.tempDirectory("pieblock-fw-hash-")
        try {
            File(directory, "a.c").writeText("first", Charsets.UTF_8)
            TestSupport.writeText(File(directory, "sub/b.h"), "header")
            val first = FirmwareBuilder.firmwareContentHash(directory.path)
            assertEquals(64, first.length)
            assertEquals(
                first,
                FirmwareBuilder.firmwareContentHash(directory.path),
                "内容没变时哈希必须稳定",
            )

            File(directory, "a.c").writeText("second", Charsets.UTF_8)
            val changed = FirmwareBuilder.firmwareContentHash(directory.path)
            assertNotEquals(first, changed, "只改实现、不改文件名也要变化")

            // build/ 是生成目录：不参与哈希，否则每次本机构建都会让缓存失效。
            File(directory, "build").mkdirs()
            TestSupport.writeText(File(directory, "build/firmware.hex"), "zzz")
            File(File(directory, "build"), "firmware.rel").writeBytes(ByteArray(32) { 7 })
            assertEquals(changed, FirmwareBuilder.firmwareContentHash(directory.path))
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun buildFingerprintVariesWithSourceKindAndCompiler() {
        fun fingerprint(code: String, kind: ProjectKind, compiler: CompilerKind): String =
            FirmwareBuilder().fingerprint(
                BuildRequest(
                    projectKind = kind,
                    sourceCode = code,
                    compiler = compiler,
                    compilerFingerprint = "compiler-v1",
                ),
            ).value

        val base = fingerprint("int main(void){}", ProjectKind.Infantry, CompilerKind.Sdcc)
        assertNotEquals(base, fingerprint("int main(void){return 0;}", ProjectKind.Infantry, CompilerKind.Sdcc))
        assertNotEquals(base, fingerprint("int main(void){}", ProjectKind.Engineer, CompilerKind.Sdcc))
        assertNotEquals(base, fingerprint("int main(void){}", ProjectKind.Infantry, CompilerKind.Keil))
        assertEquals(64, base.length)
    }

    @Test
    fun musicAndDebugProjectsPickExplicitTemplates() {
        assertEquals("BUZZER_MUSIC_GENERATED", firmwareProjectFor(ProjectKind.Music, CompilerKind.Sdcc))
        assertEquals("ROBOMASTER_INFANTRY", firmwareProjectFor(ProjectKind.Music, CompilerKind.Keil))
        assertEquals("ROBOMASTER_INFANTRY", firmwareProjectFor(ProjectKind.Debug, CompilerKind.Sdcc))
        assertEquals("ROBOMASTER_INFANTRY", firmwareProjectFor(ProjectKind.Debug, CompilerKind.Keil))
    }

    @Test
    fun artifactCacheOnlyReusesHashAndLayoutValidHex() {
        val directory = TestSupport.tempDirectory("pieblock-cache-")
        try {
            val source = File(directory, "source.hex")
            source.writeText(validHex, Charsets.UTF_8)
            val fingerprint = BuildFingerprint(value = "fingerprint", sourceHash = "source")
            val repository = BuildArtifactRepository(File(directory, "cache").path)
            val artifact = repository.store(
                sourceHex = source.path,
                log = "ok",
                artifact = BuildArtifact(
                    hexPath = source.path,
                    hexSha256 = "",
                    fingerprint = fingerprint.value,
                    sourceSha256 = fingerprint.sourceHash,
                    compiler = CompilerKind.Sdcc,
                    compilerFingerprint = "compiler",
                    templateVersion = "template",
                    builtAt = Instant.parse("2026-01-01T00:00:00Z"),
                    byteCount = 2,
                    warningCount = 0,
                ),
            )
            assertNotNull(repository.findFresh(fingerprint))
            File(artifact.hexPath).writeText("corrupt", Charsets.UTF_8)
            assertNull(repository.findFresh(fingerprint))
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun pruneDoesNotDeleteProtectedArtifacts() {
        val directory = TestSupport.tempDirectory("pieblock-prune-")
        try {
            val protected = File(directory, "protected")
            protected.mkdirs()
            TestSupport.writeText(File(protected, "firmware.hex"), validHex)
            BuildArtifactRepository(directory.path).prune(
                maxAge = Duration.ZERO,
                maxBytes = 0,
                protectedFingerprints = setOf("protected"),
            )
            assertTrue(protected.exists())
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun keilInstallationValidationLicenseAndFingerprint() {
        val directory = TestSupport.tempDirectory("pieblock-keil-")
        try {
            TestSupport.writeText(File(directory, "UV4/uVision.com"), "uv4")
            TestSupport.writeText(File(directory, "C251/BIN/C251.EXE"), "c251")
            TestSupport.writeText(File(directory, "TOOLS.INI"), "[C251]\r\n")
            val discovery = ToolchainDiscovery()
            val installation = assertNotNull(discovery.validateKeil(directory.path))
            assertTrue(ToolchainDiscovery.isLicenseFailure("ERROR L250: RESTRICTED VERSION"))
            assertTrue(ToolchainDiscovery.isLicenseFailure("LICENSE ERROR"))
            assertFalse(ToolchainDiscovery.isLicenseFailure("0 Error(s)"))
            assertEquals(64, discovery.keilFingerprint(installation).length)
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun injectableSdccBackendKeepsPublicBuildAndLayoutValidation() {
        val directory = TestSupport.tempDirectory("pieblock-backend-")
        try {
            val backend = FakeSdccBackend()
            val builder = FirmwareBuilder(
                artifacts = BuildArtifactRepository(File(directory, "artifacts").path),
                runtimeRoot = File(directory, "runtime").path,
                workRoot = File(directory, "work").path,
                sdccBackend = backend,
            )
            assertEquals(
                "native-test",
                builder.resolveCompilerFingerprint(CompilerKind.Sdcc),
            )
            val operation = builder.start(
                BuildRequest(
                    projectKind = ProjectKind.Infantry,
                    sourceCode = "void main(void) {}",
                    compiler = CompilerKind.Sdcc,
                    compilerFingerprint = "native-test",
                ),
            )
            val result = operation.await()
            assertTrue(result.success, result.log)
            assertNotNull(result.artifact)
            assertEquals(1, backend.buildCount)
            builder.cancel()
            assertTrue(backend.canceled)
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun sdccBuildPlanKeepsSourceOrderAndWritesInterruptDeclarations() {
        val directory = TestSupport.tempDirectory("pieblock-plan-")
        try {
            val resource = File(directory, "resource")
            val firmware = File(resource, "firmware")
            val toolchain = File(resource, "toolchain")
            for (path in listOf(
                File(firmware, "startup/common.c"),
                File(firmware, "projects/PROJECT/src/isr.c"),
                File(firmware, "libraries/driver.c"),
                File(firmware, "include/.keep"),
                File(firmware, "projects/PROJECT/inc/.keep"),
                File(toolchain, "include/.keep"),
                File(toolchain, "include/mcs51/.keep"),
                File(toolchain, "lib/mcs251-large-stack-auto/.keep"),
            )) {
                TestSupport.writeText(path, "")
            }
            TestSupport.writeText(
                File(firmware, "startup/common.c"),
                "void timer(void) __interrupt (2) {}",
            )
            TestSupport.writeText(
                File(firmware, "projects/PROJECT/src/isr.c"),
                "void uart(void) __interrupt (4) {}",
            )
            TestSupport.writeText(
                File(firmware, "libraries/driver.c"),
                "void driver(void) {}",
            )
            val mainSource = File(directory, "main.c")
            mainSource.writeText("void main(void) {}", Charsets.UTF_8)
            TestSupport.writeText(
                File(firmware, "build_manifest.json"),
                Json.stringify(
                    mapOf(
                        "include_dirs" to listOf("include"),
                        "compile_flags" to listOf("-mmcs251", "-c"),
                        "link_flags" to listOf("-mmcs251", "--nostdlib"),
                        "runtime_libraries" to listOf("mcs251.lib"),
                        "source_groups" to mapOf(
                            "common" to listOf("startup/common.c"),
                            "drivers" to listOf("libraries/driver.c"),
                        ),
                        "projects" to mapOf(
                            "PROJECT" to mapOf("library_groups" to listOf("drivers")),
                        ),
                    ),
                ),
            )
            val plan = SdccBuildPlan.prepare(
                resourceRoot = resource.path,
                projectName = "PROJECT",
                mainSourcePath = mainSource.path,
                outputDirectory = File(directory, "output").path,
            )
            assertEquals(
                listOf(
                    File(firmware, "startup/common.c").path,
                    File(firmware, "projects/PROJECT/src/isr.c").path,
                    mainSource.path,
                    File(firmware, "libraries/driver.c").path,
                ),
                plan.sourcePaths,
            )
            assertTrue(
                plan.compileArguments.indexOf("-mmcs251") <
                    plan.compileArguments.indexOf("-c"),
            )
            assertTrue(plan.linkArguments.contains("--nostdlib"))
            assertTrue(plan.linkArguments.contains("mcs251.lib"))
            val header = File(plan.interruptHeaderPath).readText(Charsets.UTF_8)
            assertTrue(header.contains("void timer(void) __interrupt (2);"))
            assertTrue(header.contains("void uart(void) __interrupt (4);"))
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun sdccBuildPlanResolvesKindProjectAlias() {
        val directory = TestSupport.tempDirectory("pieblock-alias-")
        try {
            val resource = File(directory, "resource")
            val firmware = File(resource, "firmware")
            val toolchain = File(resource, "toolchain")
            val project = "ROBOMASTER_INFANTRY"
            for (path in listOf(
                File(firmware, "startup/common.c"),
                File(firmware, "projects/$project/src/isr.c"),
                File(firmware, "projects/$project/inc/.keep"),
                File(firmware, "include/.keep"),
                File(toolchain, "include/.keep"),
                File(toolchain, "include/mcs51/.keep"),
                File(toolchain, "lib/mcs251-large-stack-auto/.keep"),
            )) {
                TestSupport.writeText(path, "")
            }
            val mainSource = File(directory, "main.c")
            mainSource.writeText("void main(void) {}", Charsets.UTF_8)
            TestSupport.writeText(
                File(firmware, "build_manifest.json"),
                Json.stringify(
                    mapOf(
                        "kind_projects" to mapOf("infantry" to project),
                        "include_dirs" to listOf("include"),
                        "compile_flags" to listOf("-mmcs251", "-c"),
                        "link_flags" to listOf("-mmcs251", "--nostdlib"),
                        "runtime_libraries" to listOf("mcs251.lib"),
                        "source_groups" to mapOf("common" to listOf("startup/common.c")),
                        "projects" to mapOf(project to mapOf("library_groups" to emptyList<String>())),
                    ),
                ),
            )
            val plan = SdccBuildPlan.prepare(
                resourceRoot = resource.path,
                projectName = "infantry",
                mainSourcePath = mainSource.path,
                outputDirectory = File(directory, "output").path,
            )
            assertEquals(project, plan.projectName)
            assertTrue(
                plan.sourcePaths.contains(
                    File(firmware, "projects/$project/src/isr.c").path,
                ),
            )
            assertTrue(
                plan.compileArguments.contains(
                    "-I${File(firmware, "projects/$project/inc").path}",
                ),
            )
        } finally {
            TestSupport.deleteQuietly(directory)
        }
    }

    @Test
    fun buildArtifactJsonRoundTrip() {
        val artifact = BuildArtifact(
            hexPath = "C:/build/main.hex",
            hexSha256 = "a".repeat(64),
            fingerprint = "flutter_build_v5|x",
            sourceSha256 = "b".repeat(64),
            compiler = CompilerKind.Sdcc,
            compilerFingerprint = "c".repeat(64),
            templateVersion = "1.8.0",
            builtAt = Instant.parse("2026-01-01T00:00:00Z"),
            byteCount = 128,
            warningCount = 0,
            lastFlashedAt = Instant.parse("2026-01-02T00:00:00Z"),
        )
        val text = Json.stringify(artifact.toJson())
        val parsed = BuildArtifact.fromJson(Json.parse(text).jsonObject("artifact.json"))
        assertEquals(artifact, parsed)
        assertTrue(text.contains("\"compiler\": \"sdcc\""), text)
    }

    @Test
    fun keilFingerprintRequiresValidDirectory() {
        val builder = FirmwareBuilder()
        val error = assertFailsWith<IllegalStateException> {
            builder.resolveCompilerFingerprint(CompilerKind.Keil, "Z:\\不存在的Keil目录")
        }
        assertTrue(error.message!!.contains("Keil 目录无效或缺少 C251"), error.message)
    }
}

private class FakeSdccBackend : SdccCompilerBackend {
    var buildCount: Int = 0
        private set
    var canceled: Boolean = false
        private set

    override fun resolveFingerprint(): String = "native-test"

    override fun build(
        request: BuildRequest,
        workDirectory: String,
        emit: BuildEventSink,
    ): CompilerBackendResult {
        buildCount++
        val output = File(workDirectory, "output")
        output.mkdirs()
        val hex = File(output, "firmware.hex")
        hex.writeText(TestSupport.validApplicationHex(), Charsets.UTF_8)
        val map = File(output, "firmware.map")
        map.writeText(TestSupport.validMap(), Charsets.UTF_8)
        emit.emit(BuildStage.Compiling, "fake native compile")
        return CompilerBackendResult(
            success = true,
            exitCode = 0,
            hexPath = hex.path,
            mapPath = map.path,
        )
    }

    override fun cancel() {
        canceled = true
    }
}
