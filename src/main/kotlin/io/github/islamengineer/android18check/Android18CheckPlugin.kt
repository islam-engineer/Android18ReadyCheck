package io.github.islamengineer.android18check

import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ScopedArtifacts
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.ArtifactCollection
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.attributes.Attribute
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

interface Android18CheckExtension {
    /** Fail the build when something is found. Review items never fail it. Default: false. */
    val failOnFound: Property<Boolean>

    /** Libraries to skip, as the start of their coordinates: "com.example:camera-sdk" */
    val ignore: ListProperty<String>

    /** Classes to skip after you have checked them: "com.example.LegacyCamera", or a package as "com.example.camera.*" */
    val ignoreClasses: ListProperty<String>
}

class Android18CheckPlugin : Plugin<Project> {
    override fun apply(project: Project) {
        val extension = project.extensions.create("android18Check", Android18CheckExtension::class.java)
        extension.failOnFound.convention(false)

        project.plugins.withId("com.android.application") {
            val all = project.tasks.register("android18Check") {
                it.group = "verification"
                it.description = "Finds code in the release build and its libraries that Android 18 breaks."
            }
            project.extensions.getByType(ApplicationAndroidComponentsExtension::class.java).onVariants { variant ->
                val libraries = variant.runtimeConfiguration.incoming.artifactView { view ->
                    view.attributes.attribute(Attribute.of("artifactType", String::class.java), "android-classes-jar")
                }.artifacts
                val task = project.tasks.register(
                    "android18Check" + variant.name.replaceFirstChar { it.uppercase() },
                    Android18CheckTask::class.java,
                ) {
                    it.group = "verification"
                    it.description = "Finds code in ${variant.name} and its libraries that Android 18 breaks."
                    it.appName.set(project.path)
                    it.variantName.set(variant.name)
                    it.targetSdk.set(variant.targetSdk.apiLevel)
                    it.failOnFound.set(extension.failOnFound)
                    it.ignore.set(extension.ignore)
                    it.ignoreClasses.set(extension.ignoreClasses)
                    it.libraryFiles.from(libraries.artifactFiles)
                    it.libraryNames.set(namesByPath(libraries))
                    it.htmlReport.set(project.layout.buildDirectory.file("reports/android18check/${variant.name}.html"))
                }
                variant.artifacts.forScope(ScopedArtifacts.Scope.PROJECT).use(task)
                    .toGet(ScopedArtifact.CLASSES, Android18CheckTask::appJars, Android18CheckTask::appDirs)
                if (variant.buildType == "release") all.configure { it.dependsOn(task) }
            }
        }
    }

    private fun namesByPath(artifacts: ArtifactCollection) = artifacts.resolvedArtifacts.map { set ->
        set.associate { artifact ->
            val name = when (val id = artifact.id.componentIdentifier) {
                is ModuleComponentIdentifier -> "${id.group}:${id.module}:${id.version}"
                is ProjectComponentIdentifier -> "project ${id.projectPath}"
                else -> id.displayName
            }
            artifact.file.absolutePath to name
        }
    }
}

@DisableCachingByDefault(because = "It prints its result")
abstract class Android18CheckTask : DefaultTask() {
    @get:Input abstract val appName: Property<String>
    @get:Input abstract val variantName: Property<String>
    @get:Input abstract val targetSdk: Property<Int>
    @get:Input abstract val failOnFound: Property<Boolean>
    @get:Input abstract val ignore: ListProperty<String>
    @get:Input abstract val ignoreClasses: ListProperty<String>
    @get:Classpath abstract val appJars: ListProperty<RegularFile>
    @get:Classpath abstract val appDirs: ListProperty<Directory>
    @get:Classpath abstract val libraryFiles: ConfigurableFileCollection
    @get:Internal abstract val libraryNames: MapProperty<String, String>
    @get:OutputFile abstract val htmlReport: RegularFileProperty

    init {
        // The result is printed, so it has to run every time someone asks for it.
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun check() {
        val appFiles = appJars.get().map { it.asFile } + appDirs.get().map { it.asFile }
        val helpers = ClassScanner.findHelpers(appFiles + libraryFiles.files)
        val ignoredClasses = ClassFilter(ignoreClasses.get())
        val names = libraryNames.get()
        val (ignored, libraries) = libraryFiles.files.groupBy { names[it.absolutePath] ?: it.name }.entries
            .partition { (name, _) -> ignore.get().any(name::startsWith) }
        val components = listOf(ClassScanner.scan("Your app", true, appFiles, helpers, ignoredClasses)) +
            libraries.map { (name, files) -> ClassScanner.scan(name, name.startsWith("project "), files, helpers, ignoredClasses) }
        val result = CheckResult(appName.get(), variantName.get(), targetSdk.get(), components, ignored.map { it.key })

        val html = htmlReport.get().asFile
        html.writeText(HtmlReport.render(result))
        logger.lifecycle(TextReport.render(result) + "\nReport: ${html.toURI()}")
        if (failOnFound.get() && result.found > 0) {
            throw GradleException("Android 18 Ready Check: ${result.found} found. Report: ${html.toURI()}")
        }
    }
}
