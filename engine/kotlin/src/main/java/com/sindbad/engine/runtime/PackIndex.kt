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
    val lines = buildList {
        for (id in RuntimePacks.bundled) {
            val pack = RuntimePacks.forDevice(id, abi)
            for (file in pack.files) {
                add(
                    listOf(
                        id,
                        RuntimePacks.assetDir(id),
                        RuntimePacks.assetName(id, file.name),
                        file.name,
                        file.size.toString(),
                        file.sha256,
                    ).joinToString("\t")
                )
            }
        }
    }
    output.parentFile?.mkdirs()
    output.writeText(lines.joinToString("\n", postfix = "\n"))
    println("wrote ${lines.size} pack files for $abi to $output")
}
