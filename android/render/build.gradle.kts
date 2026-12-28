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

val layeredMatte = "blending : custom, blendFunction : { srcRGB : one, srcA : zero, dstRGB : oneMinusSrcAlpha, dstA : oneMinusSrcAlpha },"
val layeredQuiet = "blending : custom, blendFunction : { srcRGB : one, srcA : zero, dstRGB : oneMinusSrcAlpha, dstA : one },"
val alphaBlend = "blending : custom, blendFunction : { srcRGB : srcAlpha, srcA : srcAlpha, dstRGB : oneMinusSrcAlpha, dstA : oneMinusSrcAlpha },"
val additive = "blending : custom, blendFunction : { srcRGB : srcAlpha, srcA : srcAlpha, dstRGB : one, dstA : one },"

val solidQuiet = "blending : custom, blendFunction : { srcRGB : one, srcA : zero, dstRGB : zero, dstA : one },"
val glowOnly = "blending : custom, blendFunction : { srcRGB : zero, srcA : one, dstRGB : one, dstA : zero },"
val glowOver = "blending : custom, blendFunction : { srcRGB : zero, srcA : one, dstRGB : one, dstA : oneMinusSrcAlpha },"
val alphaBlendQuiet = "blending : custom, blendFunction : { srcRGB : srcAlpha, srcA : zero, dstRGB : oneMinusSrcAlpha, dstA : one },"
val additiveQuiet = "blending : custom, blendFunction : { srcRGB : srcAlpha, srcA : zero, dstRGB : one, dstA : one },"

val compileMaterials = tasks.register<CompileMaterials>("compileMaterials") {
    compiler.from(matc)
    sources.set(layout.projectDirectory.dir("src/main/materials"))
    variants.set(
        mapOf(
            "scene_opaque" to "scene.mat|BLENDING=$opaque|LAYERS=0|CUTOUT=;",
            "scene_masked" to "scene.mat|BLENDING=$opaque|LAYERS=0|CUTOUT=if (base.a < materialParams.cutoff) discard;",
            "scene_blend" to "scene.mat|BLENDING=$layered|LAYERS=0|CUTOUT=;",
            "scene_blend_quiet" to "scene.mat|BLENDING=$layeredQuiet|LAYERS=0|CUTOUT=;",
            "scene_two_layers" to "scene.mat|BLENDING=$opaque|LAYERS=2|CUTOUT=;",
            "scene_four_layers" to "scene.mat|BLENDING=$opaque|LAYERS=4|CUTOUT=;",
            "planet" to "planet.mat",
            "halo" to "halo.mat",
            "spectrum" to "spectrum.mat|BLENDING=$alphaBlend",
            "toon_opaque" to "toon.mat|INNER=0|CLIPPED=0|BLENDING=$opaque|DETAILED=0|ATTRIBUTES=uv0, tangents",
            "toon_masked" to "toon.mat|INNER=0|CLIPPED=1|BLENDING=$opaque|DETAILED=0|ATTRIBUTES=uv0, tangents",
            "toon_blend" to "toon.mat|INNER=0|CLIPPED=1|BLENDING=$layeredMatte|DETAILED=0|ATTRIBUTES=uv0, tangents",
            "toon_blend_quiet" to "toon.mat|INNER=0|CLIPPED=1|BLENDING=$layeredQuiet|DETAILED=0|ATTRIBUTES=uv0, tangents",
            "toon_detailed_opaque" to "toon.mat|INNER=0|CLIPPED=0|BLENDING=$opaque|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "toon_detailed_masked" to "toon.mat|INNER=0|CLIPPED=1|BLENDING=$opaque|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "toon_detailed_blend" to "toon.mat|INNER=0|CLIPPED=1|BLENDING=$layeredMatte|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "toon_detailed_blend_quiet" to "toon.mat|INNER=0|CLIPPED=1|BLENDING=$layeredQuiet|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "toon_inner_opaque" to "toon.mat|INNER=1|CLIPPED=0|BLENDING=$opaque|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "toon_inner_masked" to "toon.mat|INNER=1|CLIPPED=1|BLENDING=$opaque|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "toon_inner_blend" to "toon.mat|INNER=1|CLIPPED=1|BLENDING=$layeredMatte|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "toon_inner_blend_quiet" to "toon.mat|INNER=1|CLIPPED=1|BLENDING=$layeredQuiet|DETAILED=1|ATTRIBUTES=uv0, uv1, tangents, color",
            "sparkle" to "sparkle.mat|BLENDING=$alphaBlend",
            "effect_blend" to "effect.mat|BLENDING=$alphaBlend|STAGE=0|RIM=0|ATTRIBUTES=uv0, color",
            "effect_rim_blend" to "effect.mat|BLENDING=$alphaBlend|STAGE=0|RIM=1|ATTRIBUTES=uv0, color, tangents",
            "effect_blend_quiet" to "effect.mat|BLENDING=$alphaBlendQuiet|STAGE=0|RIM=0|ATTRIBUTES=uv0, color",
            "effect_rim_blend_quiet" to "effect.mat|BLENDING=$alphaBlendQuiet|STAGE=0|RIM=1|ATTRIBUTES=uv0, color, tangents",
            "effect_add" to "effect.mat|BLENDING=$additive|STAGE=0|RIM=0|ATTRIBUTES=uv0, color",
            "effect_rim_add" to "effect.mat|BLENDING=$additive|STAGE=0|RIM=1|ATTRIBUTES=uv0, color, tangents",
            "effect_add_quiet" to "effect.mat|BLENDING=$additiveQuiet|STAGE=0|RIM=0|ATTRIBUTES=uv0, color",
            "effect_rim_add_quiet" to "effect.mat|BLENDING=$additiveQuiet|STAGE=0|RIM=1|ATTRIBUTES=uv0, color, tangents",
            "effect_stage_blend" to "effect.mat|BLENDING=$alphaBlend|STAGE=1|RIM=0|ATTRIBUTES=uv0, color",
            "effect_stage_blend_quiet" to "effect.mat|BLENDING=$alphaBlendQuiet|STAGE=1|RIM=0|ATTRIBUTES=uv0, color",
            "effect_stage_add" to "effect.mat|BLENDING=$additive|STAGE=1|RIM=0|ATTRIBUTES=uv0, color",
            "effect_stage_add_quiet" to "effect.mat|BLENDING=$additiveQuiet|STAGE=1|RIM=0|ATTRIBUTES=uv0, color",
            "effect_stage_solid" to "effect.mat|BLENDING=$solidQuiet|STAGE=1|RIM=0|ATTRIBUTES=uv0, color",
            "prop" to "prop.mat",
            "spectral" to "spectral.mat|BLENDING=$alphaBlendQuiet",
            "outline" to "outline.mat|CUT=0|ATTRIBUTES=tangents, color",
            "outline_cut" to "outline.mat|CUT=1|ATTRIBUTES=uv0, tangents, color",
            "glowmask" to "glowmask.mat|BLENDING=$glowOnly",
            "glowmask_over" to "glowmask.mat|BLENDING=$glowOver",
            "water" to "water.mat|BLENDING=$layeredQuiet",
            "sky" to "sky.mat",
            "highlights" to "highlights.mat",
            "glow" to "glow.mat",
            "composite" to "composite.mat",
        ),
    )
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(compileMaterials, CompileMaterials::output)
    }
}
