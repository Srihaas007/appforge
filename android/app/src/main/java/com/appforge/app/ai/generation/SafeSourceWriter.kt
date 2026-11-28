package com.appforge.app.ai.generation

import java.io.File
import java.io.IOException

/**
 * Writes validated sources under `<javaRoot>/<package dirs>/` and nowhere else.
 * Every target is checked with canonical paths, so even a file name that slipped past
 * [GenerationContract.safeFileName] cannot escape the package directory.
 */
object SafeSourceWriter {

    fun packageDir(javaRoot: File, packageName: String): File {
        require(Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$").matches(packageName)) {
            "Invalid package name: $packageName"
        }
        return File(javaRoot, packageName.replace('.', File.separatorChar))
    }

    /** Resolves [fileName] inside [dir], or throws if it would land outside it. */
    fun resolveInside(dir: File, fileName: String): File {
        val base = dir.canonicalFile
        val target = File(base, fileName).canonicalFile
        if (target.parentFile != base) {
            throw IOException("Refusing to write outside the project package directory: $fileName")
        }
        return target
    }

    /**
     * Deletes everything under [javaRoot] and writes [files] into the package directory.
     * Returns the written files.
     */
    fun replaceJavaSources(javaRoot: File, packageName: String, files: List<GeneratedFile>): List<File> {
        // Validate every target before touching the disk.
        val pkgDir = packageDir(javaRoot, packageName)
        pkgDir.mkdirs()
        val targets = files.map { f ->
            if (GenerationContract.safeFileName(f.path) != f.path) {
                throw IOException("Unsafe file name: ${f.path.take(80)}")
            }
            resolveInside(pkgDir, f.path) to f
        }
        javaRoot.listFiles()?.forEach { it.deleteRecursively() }
        pkgDir.mkdirs()
        return targets.map { (target, f) ->
            target.writeText(f.content, Charsets.UTF_8)
            target
        }
    }

    /** Reads the current sources back (used to send them to the model for a fix). */
    fun readJavaSources(javaRoot: File, packageName: String): List<GeneratedFile> {
        val dir = packageDir(javaRoot, packageName)
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".java") }
            ?.sortedBy { it.name }
            ?.map { GeneratedFile(it.name, it.readText(Charsets.UTF_8)) }
            ?: emptyList()
    }
}
