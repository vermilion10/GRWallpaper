import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.grwallpaper.render"
    compileSdk = 37
    defaultConfig.minSdk = 31
}

val matcPlatform = System.getProperty("os.name").lowercase().let {
    when {
        "windows" in it -> "windows-x86_64"
        "mac" in it -> "osx-aarch_64"
        else -> "linux-x86_64"
    }
}

val matc = configurations.create("matc") {
    isCanBeConsumed = false
}

dependencies {
    api(project(":packs"))
    api(libs.filament.android)
    api(libs.filament.gltfio)
    add(matc.name, "com.google.android.filament:matc:${libs.versions.filament.get()}:$matcPlatform@exe")
    testImplementation(libs.junit)
}

abstract class CompileMaterials @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val compiler: ConfigurableFileCollection

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: DirectoryProperty

    @get:Input
    abstract val variants: MapProperty<String, String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun compile() {
        val executable = temporaryDir.resolve(compiler.singleFile.name)
        compiler.singleFile.copyTo(executable, overwrite = true)
        executable.setExecutable(true)
        val target = output.get().asFile.resolve("materials")
        target.deleteRecursively()
        target.mkdirs()
        variants.get().forEach { (name, spec) ->
            val parts = spec.split("|")
            val source = sources.get().asFile.resolve(parts.first())
            exec.exec {
                commandLine(
                    listOf(executable.path, "-a", "opengl", "-a", "vulkan", "-p", "mobile") +
                        parts.drop(1).map { "-T$it" } +
                        listOf("-o", target.resolve("$name.filamat").path, source.path),
                )
            }
        }
    }
}

val opaque = "blending : opaque,"
val layered = "blending : custom, blendFunction : { srcRGB : one, srcA : srcAlpha, dstRGB : oneMinusSrcAlpha, dstA : oneMinusSrcAlpha },"

val unbloomed = "blending : custom, blendFunction : { srcRGB : one, srcA : zero, dstRGB : oneMinusSrcAlpha, dstA : oneMinusSrcAlpha },"
val alphaBlend = "blending : custom, blendFunction : { srcRGB : srcAlpha, srcA : srcAlpha, dstRGB : oneMinusSrcAlpha, dstA : oneMinusSrcAlpha },"
val additive = "blending : custom, blendFunction : { srcRGB : srcAlpha, srcA : srcAlpha, dstRGB : one, dstA : one },"

val compileMaterials = tasks.register<CompileMaterials>("compileMaterials") {
    compiler.from(matc)
    sources.set(layout.projectDirectory.dir("src/main/materials"))
    variants.set(
        mapOf(
            "scene_opaque" to "scene.mat|BLENDING=$opaque|CUTOUT=;",
            "scene_masked" to "scene.mat|BLENDING=$opaque|CUTOUT=if (base.a < materialParams.cutoff) discard;",
            "scene_blend" to "scene.mat|BLENDING=$layered|CUTOUT=;",
            "toon_opaque" to "toon.mat|BLENDING=$opaque|DETAILED=0|ATTRIBUTES=uv0, tangents",
            "toon_blend" to "toon.mat|BLENDING=$unbloomed|DETAILED=0|ATTRIBUTES=uv0, tangents",
            "toon_detailed_opaque" to "toon.mat|BLENDING=$opaque|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "toon_detailed_blend" to "toon.mat|BLENDING=$unbloomed|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "sparkle" to "sparkle.mat|BLENDING=$alphaBlend",
            "effect_blend" to "effect.mat|BLENDING=$alphaBlend",
            "effect_add" to "effect.mat|BLENDING=$additive",
            "outline" to "outline.mat",
            "water" to "water.mat|BLENDING=$layered",
            "sky" to "sky.mat",
            "highlights" to "highlights.mat",
            "composite" to "composite.mat",
        ),
    )
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(compileMaterials, CompileMaterials::output)
    }
}
