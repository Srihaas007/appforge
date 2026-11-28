package com.appforge.app.project

import android.content.Context
import com.appforge.core.models.BuildResult
import com.appforge.core.models.BuildResultSummary
import com.appforge.core.models.Project
import com.appforge.core.models.ProjectStatus
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Manages projects stored on-device.
 * Projects are stored in app-private storage under files/projects/
 */
class ProjectManager(private val context: Context) {
    
    private val json = Json { 
        prettyPrint = true
        ignoreUnknownKeys = true 
    }
    
    private val projectsDir: File
        get() = File(context.filesDir, "projects").also { it.mkdirs() }
    
    private val buildsDir: File
        get() = File(context.filesDir, "builds").also { it.mkdirs() }
    
    fun listProjects(): List<Project> {
        return projectsDir.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { dir ->
                val metaFile = File(dir, "project.json")
                if (metaFile.exists()) {
                    try {
                        json.decodeFromString<Project>(metaFile.readText())
                    } catch (e: Exception) {
                        null
                    }
                } else null
            }
            ?.sortedByDescending { it.modifiedAt }
            ?: emptyList()
    }
    
    fun getProject(projectId: String): Project? {
        val metaFile = File(projectsDir, "$projectId/project.json")
        return if (metaFile.exists()) {
            try {
                json.decodeFromString<Project>(metaFile.readText())
            } catch (e: Exception) {
                null
            }
        } else null
    }
    
    fun createProject(name: String, packageName: String): Project {
        val projectId = UUID.randomUUID().toString()
        val projectDir = File(projectsDir, projectId)
        projectDir.mkdirs()
        
        val project = Project(
            id = projectId,
            name = name,
            packageName = packageName,
            displayName = name
        )
        
        // Save project metadata
        File(projectDir, "project.json").writeText(json.encodeToString(project))
        
        // Create minimal project structure
        createMinimalTemplate(projectDir, packageName, name)
        
        return project
    }
    
    fun updateProject(project: Project): Project {
        val updated = project.copy(modifiedAt = System.currentTimeMillis())
        val metaFile = File(projectsDir, "${project.id}/project.json")
        metaFile.writeText(json.encodeToString(updated))
        return updated
    }
    
    fun updateBuildResult(projectId: String, result: BuildResult) {
        val project = getProject(projectId) ?: return
        val updated = project.copy(
            status = if (result.success) ProjectStatus.BUILD_SUCCEEDED else ProjectStatus.BUILD_FAILED,
            lastBuildResult = BuildResultSummary(
                buildId = result.buildId,
                success = result.success,
                timestamp = result.endTime,
                errorCount = result.diagnostics.count { it.severity == com.appforge.core.models.DiagnosticSeverity.ERROR },
                warningCount = result.diagnostics.count { it.severity == com.appforge.core.models.DiagnosticSeverity.WARNING },
                apkSizeBytes = result.apkSizeBytes
            ),
            modifiedAt = System.currentTimeMillis()
        )
        val metaFile = File(projectsDir, "$projectId/project.json")
        metaFile.writeText(json.encodeToString(updated))
    }
    
    fun getProjectDir(projectId: String): File = File(projectsDir, projectId)
    
    fun hasBuiltApk(projectId: String): Boolean {
        return getApkFile(projectId)?.exists() == true
    }
    
    fun getApkFile(projectId: String): File? {
        val project = getProject(projectId) ?: return null
        return File(buildsDir, "${projectId}/${project.name}.apk")
    }
    
    fun getBuildDir(projectId: String): File {
        return File(buildsDir, projectId).also { it.mkdirs() }
    }

    fun deleteProject(projectId: String) {
        File(projectsDir, projectId).deleteRecursively()
        File(buildsDir, projectId).deleteRecursively()
    }
    
    private fun createMinimalTemplate(projectDir: File, packageName: String, appName: String) {
        val srcDir = File(projectDir, "src/main/java/${packageName.replace('.', '/')}")
        srcDir.mkdirs()
        
        val resDir = File(projectDir, "src/main/res")
        File(resDir, "layout").mkdirs()
        File(resDir, "values").mkdirs()
        
        // MainActivity.java (using Java for simpler on-device compilation)
        File(srcDir, "MainActivity.java").writeText("""
package $packageName;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
import android.view.Gravity;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        TextView textView = new TextView(this);
        textView.setText("Hello from $appName!");
        textView.setTextSize(24f);
        textView.setGravity(Gravity.CENTER);
        
        setContentView(textView);
    }
}
""".trimIndent())
        
        // AndroidManifest.xml
        File(projectDir, "src/main/AndroidManifest.xml").writeText("""
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="$packageName">
    
    <application
        android:label="$appName"
        android:theme="@android:style/Theme.Material.Light">
        
        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        
    </application>
</manifest>
""".trimIndent())
        
        // strings.xml
        File(resDir, "values/strings.xml").writeText("""
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">$appName</string>
</resources>
""".trimIndent())
    }
}
