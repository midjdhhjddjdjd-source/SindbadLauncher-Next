package com.sindbad.engine.runtime

import java.io.File

/**
 * Writes the pinned pack index for one device ABI, so CI can fetch the pack files
 * and check them against the same digests the compiler already checked here.
 *
 * One line per file, tab separated:
 * `<id>  <asset dir>  <release asset name>  <file name>  <size>  <sha256>`.
 * Arguments: the ABI, and where to write the file.
 */
fun main(args: Array<String>) {
    val abi = args.getOrNull(0) ?: error("usage: PackIndex <abi> <output>")
    val output = File(args.getOrNull(1) ?: error("usage: PackIndex <abi> <output>"))
    val lines = mutableListOf<String>()
    for (id in RuntimePacks.bundled) {
        // A runtime with no pack for this ABI is not an error here: jre25 has no
        // 32-bit x86 pack, so an x86 APK carries only jre21. The app refuses that
        // install on the device instead, which is where it can be explained.
        val pack = try {
            RuntimePacks.forDevice(id, abi)
        } catch (error: MissingRuntimePack) {
            println("$id has no pack for $abi, so this APK does not carry it")
            continue
        }
        for (file in pack.files) {
            lines += listOf(
                id,
                RuntimePacks.assetDir(id),
                RuntimePacks.assetName(id, file.name),
                file.name,
                file.size.toString(),
                file.sha256,
            ).joinToString("\t")
        }
    }
    output.parentFile?.mkdirs()
    output.writeText(lines.joinToString("\n", postfix = "\n"))
    println("wrote ${lines.size} pack files for $abi to $output")
}
