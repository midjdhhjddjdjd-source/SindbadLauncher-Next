package com.sindbad.engine.runtime

/**
 * The pinned runtime packs, in the engine so there is one list rather than one
 * per side.
 *
 * Every size and sha256 below is the release asset's own, from the `jre-runtimes`
 * release of the old repository (release id 481130780, tag `jre-runtimes`), and
 * they match the packs bundled in the 6.0 offline APKs byte for byte. A pack that
 * does not match its digest is refused before anything is unpacked.
 *
 * The asset file names are the release assets' names: `universal.tar.xz` and
 * `bin-<arch>.tar.xz`. They go into the APK at `assets/runtimes/<id>/` under
 * exactly those names, and the on-demand two are downloaded from [DOWNLOAD_BASE].
 *
 * `jdk8` is false for all four: these packs put `bin/java` at the runtime root and
 * have no `jre/` child and no `bin/javac`, so `java.home` is the runtime directory
 * itself. The old launcher's JDK-8 check (`jre/` exists and `bin/javac` exists)
 * answers false for them too.
 */
object RuntimePacks {

    const val DOWNLOAD_BASE: String =
        "https://github.com/midjdhhjddjdjd-source/SindbadLauncher/releases/download/jre-runtimes/"

    /** The two that ship in the APK: 60.3 MiB packed, and they cover 1.20.5 and up. */
    val bundled: List<String> = listOf("jre25", "jre21")

    /** The two installed on demand: 33.0 MiB that never lands on a phone that does not need it. */
    val onDemand: List<String> = listOf("jre8", "jre17")

    val ids: List<String> = bundled + onDemand

    /** The device ABI names, as `Build.SUPPORTED_ABIS` reports them, to the pack suffix. */
    private val archOf: Map<String, String> = mapOf(
        "arm64-v8a" to "arm64",
        "armeabi-v7a" to "arm",
        "x86" to "x86",
        "x86_64" to "x86_64",
    )

    private val packs: Map<String, RuntimePack> = listOf(
        pack(
            id = "jre8",
            javaMajor = 8,
            version = "1.8.0_482",
            source = "download",
            universal = file("universal.tar.xz", 9_561_448, "514d75a012914d25d153579216d9210f32f91089a30d1fd1af23d33c62e1fe01"),
            abiFiles = listOf(
                abi("arm", 3_386_520, "606c1deddbd13401e1a2da782ee2c0abd579beef74543054067eb1d34b755cdd"),
                abi("arm64", 4_385_620, "49af1a4193d03d0b190e5e1992768046df1d02d5df258224ef02564d901010df"),
                abi("x86", 3_912_904, "c97c82178ea86d487c9398a900742c2249dd81556208c83c2e4663ff4d79329b"),
                abi("x86_64", 5_522_984, "0c63f9523db9b7e03b0fd3e13f9a3c62737b60e2fabf17ec005c199a734bf870"),
            ),
        ),
        pack(
            id = "jre17",
            javaMajor = 17,
            version = "17.0.21.1",
            source = "download",
            universal = file("universal.tar.xz", 17_155_612, "8c82167918ee78e84ea9903245fc7bf3dbd340404b9e0c0fad9a2644666912a5"),
            abiFiles = listOf(
                abi("arm", 4_058_676, "77b1c8058b6b7a2b08a8e1d199cc41a864cfcce57be061df5a542d0831e9473d"),
                abi("arm64", 4_580_344, "4e987ad08352e170ec047a19cb32dba959c3de681687ec44d08d5a8f074326dd"),
                abi("x86", 4_851_276, "36808cb750d244b12f572ffb49508e853e23ad143393f9b35c448c771f0c4743"),
                abi("x86_64", 5_960_876, "fa55999abf2aacae10d067c8d0fdcbdb6cdc9c0750b77d3ac58a98a78fe629ba"),
            ),
        ),
        pack(
            id = "jre21",
            javaMajor = 21,
            version = "21.0.13.1",
            source = "assets",
            universal = file("universal.tar.xz", 19_122_240, "7ceefa93f4db3bd3b7019e60cd8bffa8e0a91eef1dedd317d8032682bdbbc1dd"),
            abiFiles = listOf(
                abi("arm", 5_668_244, "0ecd1baea0e74aed67df7b7baa6435c5a9688075fa63e9d86873c80027080c41"),
                abi("arm64", 4_804_640, "e303d71affaa3d6fa215588f75928534c5358a2cf3f201143991d06b95cd4d5b"),
                abi("x86", 5_011_304, "02cab015d8fc7d97db63831e538c00859c9a2f9400d6237e381e5332f812f929"),
                abi("x86_64", 6_312_128, "7c20f22f60dc5df59a36b1b16b7947b57f5862ddb614662113399623b967745e"),
            ),
        ),
        pack(
            id = "jre25",
            javaMajor = 25,
            version = "25.0.5.1",
            source = "assets",
            universal = file("universal.tar.xz", 32_913_776, "8e6471a849f73b4ece16191fab24b00a83d5ad34bcd65a34139811a8f0d541cb"),
            // There is no 32-bit x86 pack for 25, and there will not be one. A device
            // that needs it gets a refusal naming the missing pack, not a 64-bit pack.
            abiFiles = listOf(
                abi("arm", 4_216_848, "4ae746946b8fba9640d28b8220995a1bf3bf3b1b9d87a234df0a17ab16455b12"),
                abi("arm64", 5_449_904, "c64de04c6fc45ec381962c92ac4f72579e0818d2812cabe6f9920c5cb51dcfaf"),
                abi("x86_64", 6_497_880, "0e3fe8d4970b2047e33ab8d355aba02d21d2c9508e0842f87a55beb8d15d17a2"),
            ),
        ),
    ).associateBy { it.id }

    fun byId(id: String): RuntimePack =
        packs[id] ?: throw IllegalArgumentException("unknown runtime id: $id")

    /**
     * The pack for [id] on a device reporting [abi], as the installer wants it: the
     * universal file first, then that ABI's file over it.
     *
     * Throws [MissingRuntimePack] when this runtime has no pack for that ABI, which
     * is the case for `jre25` on a 32-bit x86 device.
     */
    fun forDevice(id: String, abi: String): RuntimePack {
        val pack = byId(id)
        val arch = archOf[abi] ?: throw MissingRuntimePack(id, abi)
        val abiFile = pack.files.firstOrNull { it.name == "bin-$arch.tar.xz" }
            ?: throw MissingRuntimePack(id, abi)
        val universal = pack.files.first { it.name == "universal.tar.xz" }
        return pack.copy(files = listOf(universal, abiFile), arch = abi)
    }

    /** Where a bundled pack's files live inside the APK. */
    fun assetDir(id: String): String = "runtimes/$id"

    /** Where an on-demand pack's files come from. */
    fun downloadUrl(id: String, fileName: String): String = DOWNLOAD_BASE + assetName(id, fileName)

    /** The release asset name, for example `Internal-25-bin-arm64.tar.xz`. */
    fun assetName(id: String, fileName: String): String =
        "Internal-${byId(id).javaMajor}-$fileName"

    private fun pack(
        id: String,
        javaMajor: Int,
        version: String,
        source: String,
        universal: RuntimePackFile,
        abiFiles: List<RuntimePackFile>,
    ) = RuntimePack(
        id = id,
        javaMajor = javaMajor,
        arch = "",
        version = version,
        files = listOf(universal) + abiFiles,
        jdk8 = false,
        packSha256 = null,
        source = source,
    )

    private fun file(name: String, size: Long, sha256: String) = RuntimePackFile(name, size, sha256)

    private fun abi(arch: String, size: Long, sha256: String) =
        file("bin-$arch.tar.xz", size, sha256)
}

/** The runtime has no pack for this device's ABI, so nothing can be installed. */
class MissingRuntimePack(val id: String, val abi: String) :
    IllegalStateException("runtime $id has no pack for $abi")
