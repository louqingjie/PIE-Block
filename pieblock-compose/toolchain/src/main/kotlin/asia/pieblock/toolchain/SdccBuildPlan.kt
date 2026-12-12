package asia.pieblock.toolchain

import java.io.File

/**
 * 一份 SDCC 构建计划（Android/嵌入式资源的 `resourceRoot/{firmware,toolchain}` 布局）。
 *
 * 与 Dart `sdcc_build_plan.dart` 对齐：解析 `build_manifest.json`、按源码组顺序生成
 * 编译/链接参数，并把固件源码里的 `__interrupt` 声明汇总成头文件。
 */
data class SdccBuildPlan(
    val projectName: String,
    val sourcePaths: List<String>,
    val librarySourcePaths: List<String>,
    val compileArguments: List<String>,
    val linkArguments: List<String>,
    val interruptHeaderPath: String,
) {
    companion object {
        private val INTERRUPT_PATTERN = Regex(
            "^\\s*(?:static\\s+)?void\\s+([A-Za-z_]\\w*)\\s*\\(\\s*void\\s*\\)\\s*" +
                "__interrupt\\s*\\(\\s*([^)]*?)\\s*\\)",
            RegexOption.MULTILINE,
        )

        private const val INTERRUPT_HEADER_PROLOGUE =
            "#ifndef PIE_BLOCK_GENERATED_INTERRUPT_DECLARATIONS_H\n" +
                "#define PIE_BLOCK_GENERATED_INTERRUPT_DECLARATIONS_H\n" +
                "#include \"STC32Gxx.h\"\n#include <stdlib.h>\n"

        fun prepare(
            resourceRoot: String,
            projectName: String,
            mainSourcePath: String,
            outputDirectory: String,
        ): SdccBuildPlan {
            val firmware = File(resourceRoot, "firmware")
            val toolchain = File(resourceRoot, "toolchain")
            val manifestFile = File(firmware, "build_manifest.json")
            if (!manifestFile.isFile) {
                throw IllegalStateException("Android SDCC 资源缺少 build_manifest.json")
            }
            val manifest = Json.parse(manifestFile.readText(Charsets.UTF_8))
                .jsonObject("build_manifest.json")
            val groups = manifest.requiredObject("source_groups", "build_manifest.json")
            val projects = manifest.requiredObject("projects", "build_manifest.json")
            val kindProjects = manifest.optionalObject("kind_projects")
            val resolvedProject = (
                if (projects.containsKey(projectName)) projectName
                else kindProjects?.get(projectName) as? String
                ) ?: throw IllegalStateException("SDCC 构建清单缺少项目：$projectName")
            val spec = projects[resolvedProject].jsonObject("SDCC 构建清单项目 $resolvedProject")

            val relativeSources = ArrayList<String>()
            val relativeLibraries = ArrayList<String>()
            fun addSource(value: String) {
                if (!relativeSources.contains(value)) relativeSources.add(value)
            }

            groups.requiredList("common", "build_manifest.json").forEach { addSource(it.toString()) }
            addSource("projects/$resolvedProject/src/isr.c")
            addSource("projects/$resolvedProject/src/main.c")
            for (groupValue in spec.requiredList("library_groups", "SDCC 构建清单项目 $resolvedProject")) {
                val groupName = groupValue.toString()
                val group = groups[groupName]?.jsonList("SDCC 构建清单源码组 $groupName")
                    ?: throw IllegalStateException("SDCC 构建清单缺少源码组：$groupName")
                for (value in group) {
                    val relative = value.toString()
                    addSource(relative)
                    if (!relativeLibraries.contains(relative)) relativeLibraries.add(relative)
                }
            }

            fun resolveSource(relative: String): String =
                if (relative.endsWith("/src/main.c")) {
                    mainSourcePath
                } else {
                    File(firmware, relative.replace('/', File.separatorChar)).path
                }

            val sources = relativeSources.map { resolveSource(it) }
            for (source in sources) {
                if (!File(source).isFile) {
                    throw IllegalStateException("Android SDCC 固件源码缺失：$source")
                }
            }
            val librarySources = relativeLibraries.map { resolveSource(it) }

            File(outputDirectory).mkdirs()
            val interruptHeader = File(outputDirectory, "generated_interrupt_declarations.h").path
            writeInterruptHeader(sources, interruptHeader)

            val includeArguments = ArrayList<String>()
            includeArguments.add("-I${File(toolchain, "include").path}")
            includeArguments.add("-I${File(File(toolchain, "include"), "mcs51").path}")
            manifest.requiredList("include_dirs", "build_manifest.json").forEach { directory ->
                includeArguments.add(
                    "-I${File(firmware, directory.toString().replace('/', File.separatorChar)).path}",
                )
            }
            includeArguments.add("-I${File(File(firmware, "projects"), "$resolvedProject/inc").path}")

            val compileArguments = ArrayList<String>()
            manifest.requiredList("compile_flags", "build_manifest.json")
                .forEach { compileArguments.add(it.toString()) }
            compileArguments.addAll(includeArguments)

            val linkArguments = ArrayList<String>()
            manifest.requiredList("link_flags", "build_manifest.json")
                .forEach { linkArguments.add(it.toString()) }
            linkArguments.add(
                "-L${File(File(toolchain, "lib"), "mcs251-large-stack-auto").path}",
            )
            linkArguments.addAll(includeArguments)
            manifest.requiredList("runtime_libraries", "build_manifest.json")
                .forEach { linkArguments.add(it.toString()) }

            return SdccBuildPlan(
                projectName = resolvedProject,
                sourcePaths = sources,
                librarySourcePaths = librarySources,
                compileArguments = compileArguments,
                linkArguments = linkArguments,
                interruptHeaderPath = interruptHeader,
            )
        }

        /**
         * 汇总固件源码里的中断服务函数声明。
         *
         * 生成的头文件会被 `sdcc --include` 插到生成的 `main.c` 最前面：源码里的
         * `__interrupt` 声明分散在 isr.c 等文件，`main.c` 调用的函数需要在这里声明。
         */
        internal fun writeInterruptHeader(sources: List<String>, destination: String) {
            val declarations = sortedSetOf<String>()
            for (source in sources) {
                val text = File(source).readText(Charsets.UTF_8)
                for (match in INTERRUPT_PATTERN.findAll(text)) {
                    declarations.add(
                        "void ${match.groupValues[1]}(void) __interrupt (" +
                            "${match.groupValues[2].trim()});",
                    )
                }
            }
            File(destination).writeText(
                INTERRUPT_HEADER_PROLOGUE + declarations.joinToString("\n") + "\n#endif\n",
                Charsets.UTF_8,
            )
        }
    }
}
