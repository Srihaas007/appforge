package com.appforge.app.build

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.appforge.app.project.ProjectManager
import com.appforge.compiler.api.BuildEngine
import com.appforge.compiler.api.BuildEvent
import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import com.appforge.core.models.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Date
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.security.auth.x500.X500Principal

/**
 * On-device APK build engine using pure Java/Kotlin implementations.
 * 
 * Build pipeline:
 * 1. Resource compilation - Binary XML generation
 * 2. Java compilation - ECJ (Eclipse Compiler for Java)
 * 3. DEX conversion - D8 library
 * 4. Packaging - ZIP utilities
 * 5. Signing - Android apksig library
 */
class OnDeviceBuildEngine(private val context: Context) : BuildEngine {
    
    private val projectManager = ProjectManager(context)
    private val javaCompiler = EcjJavaCompiler(context)
    private val dexCompiler = D8DexCompiler(context)
    private val apkPackager = SimpleApkPackager(context)
    private val apkSigner = KeystoreApkSigner(context)
    
    override suspend fun build(request: BuildRequest): Flow<BuildEvent> = flow {
        val buildId = UUID.randomUUID().toString()
        val startTime = System.currentTimeMillis()
        val stages = mutableListOf<BuildStageResult>()
        val diagnostics = mutableListOf<CompilerDiagnostic>()
        
        emit(BuildEvent.Started(buildId))
        
        try {
            val project = projectManager.getProject(request.projectId)
                ?: throw IllegalArgumentException("Project not found: ${request.projectId}")
            
            val projectDir = projectManager.getProjectDir(request.projectId)
            val buildDir = projectManager.getBuildDir(request.projectId)
            
            // Clean build directory
            buildDir.deleteRecursively()
            buildDir.mkdirs()
            
            // Stage 1: Compile Java sources
            emit(progress(buildId, BuildStage.JAVA_COMPILATION, 0.1f, "Compiling Java code..."))
            val javaStart = System.currentTimeMillis()
            
            val sourceDir = File(projectDir, "src/main/java")
            val classesDir = File(buildDir, "classes")
            classesDir.mkdirs()
            
            val javaResult = javaCompiler.compile(
                sourceDir = sourceDir,
                outputDir = classesDir,
                classpath = getAndroidClasspath()
            )
            
            stages.add(BuildStageResult(
                stage = BuildStage.JAVA_COMPILATION,
                success = javaResult.success,
                durationMs = System.currentTimeMillis() - javaStart,
                message = if (javaResult.success) "Compiled ${javaResult.classCount} classes" 
                         else "Compilation failed: ${javaResult.errors.firstOrNull()}"
            ))
            diagnostics.addAll(javaResult.diagnostics)
            
            if (!javaResult.success) {
                throw CompilationException("Java compilation failed", javaResult.errors)
            }
            
            emit(progress(buildId, BuildStage.JAVA_COMPILATION, 0.3f, "Java compilation complete"))
            
            // Stage 2: Convert to DEX
            emit(progress(buildId, BuildStage.DEX_CONVERSION, 0.35f, "Converting to DEX..."))
            val dexStart = System.currentTimeMillis()
            
            val dexDir = File(buildDir, "dex")
            dexDir.mkdirs()
            
            val dexResult = dexCompiler.compile(
                classesDir = classesDir,
                outputDir = dexDir,
                minApi = project.minSdk
            )
            
            stages.add(BuildStageResult(
                stage = BuildStage.DEX_CONVERSION,
                success = dexResult.success,
                durationMs = System.currentTimeMillis() - dexStart,
                message = if (dexResult.success) "Created ${dexResult.dexFiles.size} DEX file(s)"
                         else "DEX conversion failed: ${dexResult.error}"
            ))
            
            if (!dexResult.success) {
                throw CompilationException("DEX conversion failed", listOf(dexResult.error ?: "Unknown error"))
            }
            
            emit(progress(buildId, BuildStage.DEX_CONVERSION, 0.5f, "DEX conversion complete"))
            
            // Stage 3: Package APK
            emit(progress(buildId, BuildStage.PACKAGING, 0.55f, "Packaging APK..."))
            val packStart = System.currentTimeMillis()
            
            val manifestFile = File(projectDir, "src/main/AndroidManifest.xml")
            val unsignedApk = File(buildDir, "unsigned.apk")
            
            // Launcher icon: the project's icon spec (from the model) or one derived from the name.
            val iconSpec = com.appforge.app.project.ProjectHistory(projectDir).icon()
                ?: com.appforge.app.ai.generation.IconSpec.fallback(project.name)
            val configStore = com.appforge.app.project.AppConfigStore(projectDir)
            val appConfig = configStore.load()
            val customIcon = configStore.customIconPng()
            val iconPngs = try {
                if (customIcon != null) IconRenderer.renderCustom(customIcon) else IconRenderer.renderAll(iconSpec)
            } catch (e: Exception) {
                Log.w(TAG, "Icon rendering failed; packaging without an icon", e)
                null
            }
            val permissions = appConfig.permissions.mapNotNull { com.appforge.app.ai.generation.GenerationContract.ALLOWED_PERMISSIONS[it] }
            com.appforge.app.ai.generation.GenLog.i("Packaging ${project.packageName} versionCode=${project.versionCode} versionName=${project.versionName} " +
                "label='${project.name}'${if (appConfig.nameOverride != null) " (user name)" else ""} " +
                (if (customIcon != null) "icon=custom image (${customIcon.size} bytes)" else "icon='${iconSpec.glyph}' ${iconSpec.background}") +
                " permissions=${appConfig.permissions.ifEmpty { listOf("none") }.joinToString(",")}" +
                " activities=${(listOf("MainActivity") + appConfig.activities).joinToString(",")}")

            val packResult = apkPackager.packageApk(
                manifestFile = manifestFile,
                dexFiles = dexResult.dexFiles,
                resourcesDir = File(projectDir, "src/main/res"),
                outputApk = unsignedApk,
                packageName = project.packageName,
                versionCode = project.versionCode,
                versionName = project.versionName,
                iconPngs = iconPngs,
                appLabel = project.name,
                permissions = permissions,
                extraActivities = appConfig.activities
            )
            
            stages.add(BuildStageResult(
                stage = BuildStage.PACKAGING,
                success = packResult.success,
                durationMs = System.currentTimeMillis() - packStart,
                message = if (packResult.success) "APK packaged" else "Packaging failed: ${packResult.error}"
            ))
            
            if (!packResult.success) {
                throw CompilationException("Packaging failed", listOf(packResult.error ?: "Unknown error"))
            }
            
            emit(progress(buildId, BuildStage.PACKAGING, 0.7f, "Packaging complete"))
            
            // Stage 4: Sign APK
            emit(progress(buildId, BuildStage.SIGNING, 0.75f, "Signing APK..."))
            val signStart = System.currentTimeMillis()
            
            val signedApk = File(buildDir, "${project.name}.apk")
            val keyAlias = getOrCreateSigningKey(project.id)
            
            val signResult = apkSigner.sign(
                inputApk = unsignedApk,
                outputApk = signedApk,
                keyAlias = keyAlias
            )
            
            stages.add(BuildStageResult(
                stage = BuildStage.SIGNING,
                success = signResult.success,
                durationMs = System.currentTimeMillis() - signStart,
                message = if (signResult.success) "APK signed with $keyAlias" else "Signing failed: ${signResult.error}"
            ))
            
            if (!signResult.success) {
                throw CompilationException("Signing failed", listOf(signResult.error ?: "Unknown error"))
            }
            
            emit(progress(buildId, BuildStage.SIGNING, 0.95f, "Signing complete"))
            
            // Clean up unsigned APK
            unsignedApk.delete()
            
            emit(progress(buildId, BuildStage.VERIFICATION, 1.0f, "Build complete!"))
            
            val endTime = System.currentTimeMillis()
            val result = BuildResult(
                buildId = buildId,
                projectId = request.projectId,
                success = true,
                startTime = startTime,
                endTime = endTime,
                apkPath = signedApk.absolutePath,
                apkSizeBytes = signedApk.length(),
                diagnostics = diagnostics,
                stages = stages
            )
            
            emit(BuildEvent.Completed(result))
            
        } catch (e: CompilationException) {
            Log.e(TAG, "Compilation failed", e)
            val endTime = System.currentTimeMillis()
            emit(BuildEvent.Completed(BuildResult(
                buildId = buildId,
                projectId = request.projectId,
                success = false,
                startTime = startTime,
                endTime = endTime,
                diagnostics = e.errors.map { CompilerDiagnostic(DiagnosticSeverity.ERROR, it) },
                stages = stages
            )))
        } catch (e: Exception) {
            Log.e(TAG, "Build failed", e)
            emit(BuildEvent.Failed(AppForgeError.UnknownError(e.message ?: "Unknown error", e)))
        }
    }.flowOn(Dispatchers.IO)
    
    override suspend fun getBuildStatus(buildId: String): Result<BuildResult?, AppForgeError> {
        return Result.success(null)
    }
    
    override suspend fun cancelBuild(buildId: String): Result<Boolean, AppForgeError> {
        return Result.success(false)
    }
    
    override suspend fun listBuilds(projectId: String, limit: Int): Result<List<BuildResult>, AppForgeError> {
        return Result.success(emptyList())
    }
    
    override suspend fun cleanBuild(projectId: String): Result<Unit, AppForgeError> {
        return withContext(Dispatchers.IO) {
            try {
                projectManager.getBuildDir(projectId).deleteRecursively()
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(AppForgeError.IoError(e.message ?: "Failed to clean build"))
            }
        }
    }
    
    fun requestInstall(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
        }
        
        context.startActivity(intent)
    }
    
    private fun getAndroidClasspath(): List<File> {
        val bootclasspath = System.getProperty("java.boot.class.path")
        return bootclasspath?.split(File.pathSeparator)?.map { File(it) } ?: emptyList()
    }
    
    /**
     * One signing key per project, kept in the AndroidKeyStore under `appforge_<projectId>`.
     * It is created on the first build and reused for every later build of the same project, so
     * rebuilt/changed versions install as updates over the installed app. (Keys survive AppForge
     * updates; uninstalling AppForge deletes them.)
     */
    private suspend fun getOrCreateSigningKey(projectId: String): String = withContext(Dispatchers.IO) {
        val alias = "appforge_$projectId"
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        
        if (!keyStore.containsAlias(alias)) {
            com.appforge.app.ai.generation.GenLog.i("Signing key: creating $alias (first build of this project)")
            apkSigner.createSigningKey(alias)
        } else {
            com.appforge.app.ai.generation.GenLog.i("Signing key: reusing $alias")
        }
        
        alias
    }
    
    private fun progress(buildId: String, stage: BuildStage, progress: Float, message: String): BuildEvent.Progress {
        return BuildEvent.Progress(BuildProgress(buildId, stage, progress, message))
    }
    
    companion object {
        private const val TAG = "OnDeviceBuildEngine"
    }
}

class CompilationException(message: String, val errors: List<String>) : Exception(message)
