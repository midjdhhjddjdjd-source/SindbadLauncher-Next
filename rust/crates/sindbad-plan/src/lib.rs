//! The launch plan: everything the engine needs to start a JVM, decided once.
//!
//! The shape is the engine's contract (`engine/contract/launch_plan.schema.json`),
//! so this crate serialises to exactly those field names. Two rules from the
//! contract are enforced here rather than left to the caller:
//!
//! * `java.home` is the finished directory. For a JDK 8 runtime the JRE lives
//!   under `jre/`, and Rust resolves that, so the engine never appends it.
//! * a runtime directory without our `runtime.json` is not installed. A
//!   half-unpacked directory must never be picked, because it fails deep inside
//!   `dlopen` instead of at the door.

use std::collections::BTreeMap;
use std::fs;
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};

use sindbad_instance::{LaunchTarget, ResolutionRule};
use sindbad_manifest::VersionJson;

pub const SCHEMA_VERSION: u32 = 1;
pub const RUNTIME_MANIFEST: &str = "runtime.json";
/// Pre-1.17 versions do not declare a Java version; they run on 8.
pub const DEFAULT_JAVA_MAJOR: u32 = 8;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RuntimeManifest {
    pub id: String,
    pub java_major: u32,
    #[serde(default)]
    pub arch: String,
    #[serde(default)]
    pub jdk8: bool,
    #[serde(default)]
    pub pack_sha256: Option<String>,
    #[serde(default)]
    pub installed_at: Option<String>,
    #[serde(default)]
    pub source: Option<String>,
    /// Natives that are for another architecture but that a launch never loads.
    ///
    /// The seal refuses a runtime when a library the launch needs is the wrong
    /// machine, and records the rest here instead: a pack can carry one foreign
    /// library nobody loads, and condemning the whole runtime over it would leave
    /// a device with no runtime at all.
    #[serde(default)]
    pub warnings: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct InstalledRuntime {
    pub manifest: RuntimeManifest,
    /// The runtime's own directory, as the id names it.
    pub root: PathBuf,
}

impl InstalledRuntime {
    /// The directory to hand to the engine as `java.home`: the runtime root, or
    /// its `jre/` child for a JDK 8 layout.
    pub fn java_home(&self) -> PathBuf {
        if self.manifest.jdk8 {
            self.root.join("jre")
        } else {
            self.root.clone()
        }
    }

    pub fn java_binary(&self) -> PathBuf {
        self.java_home().join("bin").join("java")
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PlanError {
    NoRuntime { required: u32, available: Vec<u32> },
    /// The instance names a runtime that is not installed. Refused by name rather than
    /// silently replaced with another one: a person who chose Java 17 and got Java 21
    /// has a bug they cannot see.
    UnknownRuntime { named: String, available: Vec<String> },
    NoMainClass,
    Json(String),
    Io(String),
}

impl std::fmt::Display for PlanError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            PlanError::UnknownRuntime { named, available } => write!(
                f,
                "this instance asks for the runtime '{named}', which is not installed (installed: {})",
                if available.is_empty() { "none".to_string() } else { available.join(", ") }
            ),
            PlanError::NoRuntime { required, available } => write!(
                f,
                "no Java {required} runtime is installed (installed: {})",
                if available.is_empty() {
                    "none".to_string()
                } else {
                    available
                        .iter()
                        .map(u32::to_string)
                        .collect::<Vec<_>>()
                        .join(", ")
                }
            ),
            PlanError::NoMainClass => write!(f, "the merged manifest has no main class"),
            PlanError::Json(message) => write!(f, "invalid manifest: {message}"),
            PlanError::Io(message) => write!(f, "io error: {message}"),
        }
    }
}

impl std::error::Error for PlanError {}

/// Every runtime directory under `root` that carries a `runtime.json`. The
/// directory name is the id, and a directory without the manifest is skipped.
pub fn discover_runtimes(root: &Path) -> Vec<InstalledRuntime> {
    let mut found = Vec::new();
    let Ok(entries) = fs::read_dir(root) else {
        return found;
    };
    for entry in entries.flatten() {
        let path = entry.path();
        if !path.is_dir() {
            continue;
        }
        let manifest_path = path.join(RUNTIME_MANIFEST);
        let Ok(text) = fs::read_to_string(&manifest_path) else {
            continue;
        };
        let Ok(manifest) = serde_json::from_str::<RuntimeManifest>(&text) else {
            continue;
        };
        found.push(InstalledRuntime {
            manifest,
            root: path,
        });
    }
    found.sort_by(|a, b| a.manifest.java_major.cmp(&b.manifest.java_major));
    found
}

/// What the installer has to be told about a runtime before it unpacks anything.
///
/// The id is the folder under the runtimes root and nothing else: no prefix, no
/// display text. `jdk8` is true only for the Java 8 layout, where `java.home` is
/// the `jre/` child rather than the runtime root.
/// The install time, in RFC 3339 UTC.
///
/// The seal writes the manifest, so the seal stamps the time: that is what gives
/// the clock one owner. No date crate is pulled in for it; a calendar conversion is
/// a dozen lines and this crate stays dependency-light.
pub fn now_rfc3339() -> String {
    let seconds = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|elapsed| elapsed.as_secs())
        .unwrap_or(0);
    let days = (seconds / 86_400) as i64;
    let of_day = seconds % 86_400;
    let (year, month, day) = civil_from_days(days);
    format!(
        "{year:04}-{month:02}-{day:02}T{:02}:{:02}:{:02}Z",
        of_day / 3600,
        (of_day % 3600) / 60,
        of_day % 60
    )
}

/// Days since the Unix epoch to a civil date, by Howard Hinnant's algorithm.
fn civil_from_days(days: i64) -> (i64, u32, u32) {
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365;
    let year = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = doy - (153 * mp + 2) / 5 + 1;
    let month = if mp < 10 { mp + 3 } else { mp - 9 };
    (if month <= 2 { year + 1 } else { year }, month as u32, day as u32)
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RuntimeSpec {
    pub id: String,
    pub java_major: u32,
    #[serde(default)]
    pub arch: String,
    #[serde(default)]
    pub jdk8: bool,
    #[serde(default)]
    pub pack_sha256: Option<String>,
    #[serde(default)]
    pub source: Option<String>,
    /// When the runtime was installed. Rust stamps it if the caller leaves it out.
    #[serde(default)]
    pub installed_at: Option<String>,
}

impl RuntimeSpec {
    fn manifest(&self) -> RuntimeManifest {
        RuntimeManifest {
            id: self.id.clone(),
            java_major: self.java_major,
            arch: self.arch.clone(),
            jdk8: self.jdk8,
            pack_sha256: self.pack_sha256.clone(),
            installed_at: Some(self.installed_at.clone().unwrap_or_else(now_rfc3339)),
            source: self.source.clone(),
            warnings: Vec::new(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum RuntimeInstallError {
    /// The id is not a single plain folder name.
    BadId(String),
    /// A runtime is already installed under that id and no force was given.
    AlreadyInstalled(String),
    /// The unpacked tree is not what a runtime has to look like.
    Incomplete(String),
    Io(String),
}

impl std::fmt::Display for RuntimeInstallError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            RuntimeInstallError::BadId(id) => {
                write!(f, "'{id}' is not a valid runtime id: it has to be one plain folder name")
            }
            RuntimeInstallError::AlreadyInstalled(id) => {
                write!(f, "runtime {id} is already installed")
            }
            RuntimeInstallError::Incomplete(what) => write!(f, "{what}"),
            RuntimeInstallError::Io(message) => write!(f, "io error: {message}"),
        }
    }
}

impl std::error::Error for RuntimeInstallError {}

/// Whether an id can be a folder under the runtimes root: letters, digits,
/// dashes, underscores and dots, never a path and never a dot-only name.
pub fn is_valid_runtime_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 64
        && !id.starts_with('.')
        && id
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_' || c == '.')
}

/// The runtime's directory, with the id checked first so a bad id can never
/// point outside the runtimes root.
pub fn runtime_dir(root: &Path, id: &str) -> Result<PathBuf, RuntimeInstallError> {
    if !is_valid_runtime_id(id) {
        return Err(RuntimeInstallError::BadId(id.to_string()));
    }
    Ok(root.join(id))
}

/// Where the java binary sits inside a runtime, which is the one thing the seal
/// checks before the runtime counts as installed.
pub fn java_binary_relative(jdk8: bool) -> PathBuf {
    if jdk8 {
        PathBuf::from("jre").join("bin").join("java")
    } else {
        PathBuf::from("bin").join("java")
    }
}

/// Seal an unpacked runtime: check it has a java binary, then write
/// `runtime.json` last and atomically.
///
/// Until this returns, nothing in the tree counts the directory as installed,
/// which is why a killed unpack leaves an invisible half-directory rather than a
/// broken runtime. The manifest goes through a temporary file and a rename so a
/// torn write cannot produce a manifest that parses halfway.
/// The natives a launch loads, by file name. Everything else in a runtime is
/// optional, so a foreign one is a warning rather than a refusal.
pub const REQUIRED_NATIVES: [&str; 10] = [
    "libjli.so",
    "libjvm.so",
    "libfreetype.so",
    "libverify.so",
    "libjava.so",
    "libnet.so",
    "libnio.so",
    "libawt.so",
    "libawt_headless.so",
    "libfontmanager.so",
];

/// The ELF `e_machine` value this launcher's runtimes must carry for an architecture.
///
/// The names are the ones a plan uses: the device ABI string (`x86_64`,
/// `arm64-v8a`, `armeabi-v7a`, `x86`) and the bare names the same architectures go
/// by elsewhere (`aarch64`, `arm64`, `arm`). An unknown name returns `None` and the
/// seal does not guess an architecture it cannot check.
fn elf_machine_for_arch(arch: &str) -> Option<u16> {
    match arch {
        "x86_64" | "amd64" | "x64" => Some(62),
        "arm64-v8a" | "aarch64" | "arm64" => Some(183),
        "armeabi-v7a" | "arm" | "arm32" => Some(40),
        "x86" | "i386" | "i486" | "i586" | "i686" => Some(3),
        _ => None,
    }
}

fn elf_machine_name(machine: u16) -> &'static str {
    match machine {
        3 => "x86",
        40 => "ARM",
        62 => "x86-64",
        183 => "AArch64",
        243 => "RISC-V",
        _ => "an unknown architecture",
    }
}

/// The `e_machine` field of an ELF file, or `None` when the file is not ELF.
///
/// Only the header is needed: the magic, the byte order at offset 5, and the
/// machine at offset 18. Both 32- and 64-bit ELF put it in the same place.
fn elf_machine(path: &Path) -> Option<u16> {
    let header = fs::read(path).ok()?;
    if header.len() < 20 || &header[0..4] != b"\x7fELF" {
        return None;
    }
    let raw = [header[18], header[19]];
    Some(if header[5] == 1 {
        u16::from_le_bytes(raw)
    } else {
        u16::from_be_bytes(raw)
    })
}

/// Every `.so` under `dir`, at any depth.
fn collect_shared_objects(dir: &Path, found: &mut Vec<PathBuf>) {
    let Ok(entries) = fs::read_dir(dir) else {
        return;
    };
    for entry in entries.flatten() {
        let path = entry.path();
        if path.is_dir() {
            collect_shared_objects(&path, found);
        } else if path.extension().map(|ext| ext == "so").unwrap_or(false) {
            found.push(path);
        }
    }
}

pub fn seal_runtime(
    root: &Path,
    spec: &RuntimeSpec,
) -> Result<InstalledRuntime, RuntimeInstallError> {
    let dir = runtime_dir(root, &spec.id)?;
    if !dir.is_dir() {
        return Err(RuntimeInstallError::Incomplete(format!(
            "runtime {} has no directory to seal",
            spec.id
        )));
    }
    let binary = dir.join(java_binary_relative(spec.jdk8));
    if !binary.is_file() {
        return Err(RuntimeInstallError::Incomplete(format!(
            "runtime {} is missing {}",
            spec.id,
            java_binary_relative(spec.jdk8).display()
        )));
    }
    // A runtime whose natives are for another architecture cannot run, and it must
    // never be sealed as installed: the launch would fail inside `dlopen` with a
    // message about a file nobody chose. The packs are built per architecture, but a
    // pack built wrong can carry a single foreign library, so every native is read.
    let mut foreign_warnings: Vec<String> = Vec::new();
    if let Some(expected) = elf_machine_for_arch(&spec.arch) {
        let mut natives = Vec::new();
        collect_shared_objects(&dir, &mut natives);
        let mut required_foreign: Vec<String> = Vec::new();
        let mut warnings: Vec<String> = Vec::new();
        for native in &natives {
            let Some(machine) = elf_machine(native) else {
                continue;
            };
            if machine == expected {
                continue;
            }
            let relative = native.strip_prefix(&dir).unwrap_or(native).display().to_string();
            let note = format!(
                "{relative} is {} where this device is {}",
                elf_machine_name(machine),
                elf_machine_name(expected),
            );
            let file_name = native.file_name().and_then(|name| name.to_str()).unwrap_or("");
            if REQUIRED_NATIVES.contains(&file_name) {
                required_foreign.push(note);
            } else {
                warnings.push(note);
            }
        }
        if !required_foreign.is_empty() {
            return Err(RuntimeInstallError::Incomplete(format!(
                "runtime {} holds libraries this launch needs, built for another architecture: {}",
                spec.id,
                required_foreign.join("; ")
            )));
        }
        foreign_warnings = warnings;
    }
    let mut manifest = spec.manifest();
    manifest.warnings = foreign_warnings;
    if manifest.installed_at.is_none() {
        manifest.installed_at = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .ok()
            .map(|elapsed| elapsed.as_secs().to_string());
    }
    let json = serde_json::to_string_pretty(&manifest)
        .map_err(|error| RuntimeInstallError::Io(error.to_string()))?;
    let temporary = dir.join("runtime.json.tmp");
    fs::write(&temporary, json)
        .map_err(|error| RuntimeInstallError::Io(format!("{}: {error}", temporary.display())))?;
    fs::rename(&temporary, dir.join(RUNTIME_MANIFEST))
        .map_err(|error| RuntimeInstallError::Io(format!("{}: {error}", dir.display())))?;
    Ok(InstalledRuntime {
        manifest,
        root: dir,
    })
}

/// One installed runtime by id, if it is installed.
pub fn installed_runtime(root: &Path, id: &str) -> Option<InstalledRuntime> {
    let dir = runtime_dir(root, id).ok()?;
    let text = fs::read_to_string(dir.join(RUNTIME_MANIFEST)).ok()?;
    let manifest = serde_json::from_str::<RuntimeManifest>(&text).ok()?;
    Some(InstalledRuntime {
        manifest,
        root: dir,
    })
}

/// Exact major first, then the highest installed. A runtime that is too old is
/// still better than no runtime only if the caller asked for a minimum, which it
/// does not: the plan needs the major the game declares.
pub fn select_runtime(
    runtimes: &[InstalledRuntime],
    required_major: u32,
) -> Result<&InstalledRuntime, PlanError> {
    if let Some(exact) = runtimes
        .iter()
        .find(|runtime| runtime.manifest.java_major == required_major)
    {
        return Ok(exact);
    }
    match runtimes.iter().max_by_key(|runtime| runtime.manifest.java_major) {
        Some(highest) => Ok(highest),
        None => Err(PlanError::NoRuntime {
            required: required_major,
            available: Vec::new(),
        }),
    }
}

/// The Java major the game asks for, or 8 for versions that predate the field.
pub fn required_java_major(version: &VersionJson) -> u32 {
    version
        .java_version
        .as_ref()
        .and_then(|java| java.major_version)
        .unwrap_or(DEFAULT_JAVA_MAJOR)
}

/// `R` for a modern runtime, `R/jre` for a JDK 8 layout.
fn runtime_base(runtime: &InstalledRuntime) -> PathBuf {
    if runtime.manifest.jdk8 {
        runtime.root.join("jre")
    } else {
        runtime.root.clone()
    }
}

/// Candidate directory names for one segment of the runtime's arch string.
/// `x86` is the one arch that is not named after itself in a JRE.
fn arch_candidates(segment: &str) -> Vec<String> {
    match segment {
        "x86" | "i386" | "i486" | "i586" | "i686" => {
            vec!["i386".into(), "i486".into(), "i586".into(), "x86".into()]
        }
        other => vec![other.to_string()],
    }
}

/// The directory the runtime's libraries live in: `libDir` in the contract, which
/// is `R` (or `R/jre`) plus `/lib/<arch>`.
///
/// `<arch>` is resolved by walking the arch string segment by segment against
/// `lib/<segment>`, with x86 mapped to the i386/i486/i586 paths first. When no
/// segment matches a real directory the answer is plain `lib`, not a failure: an
/// unknown arch should still produce a plan, and a missing library then names
/// itself instead of dlopen failing blind.
///
/// The plain `lib` answer is the normal case for our own packs, not an edge case.
/// Their ABI pack lays the libraries flat: `lib/libjli.so` and
/// `lib/server/libjvm.so`, with no `lib/<arch>/` directory anywhere. `lib/<arch>`
/// is the old launcher's JDK 8 layout, and the walk above is there for a runtime
/// that still has it.
pub fn runtime_lib_dir(runtime: &InstalledRuntime) -> PathBuf {
    let base = runtime_base(runtime);
    let lib = base.join("lib");
    let arch = runtime.manifest.arch.clone();

    // The whole arch string first, then its segments, then the aliases.
    let mut candidates: Vec<String> = Vec::new();
    let whole: String = arch
        .chars()
        .map(|c| if c == '-' { '_' } else { c })
        .collect();
    if !whole.is_empty() {
        candidates.push(whole.clone());
    }
    for segment in whole.split('_').filter(|segment| !segment.is_empty()) {
        for candidate in arch_candidates(segment) {
            if !candidates.contains(&candidate) {
                candidates.push(candidate);
            }
        }
    }
    for candidate in candidates {
        let path = lib.join(&candidate);
        if path.is_dir() {
            return path;
        }
    }
    lib
}

/// The runtime libraries, in the order the executor must dlopen them.
///
/// Every path is present in the list even when the file is not on disk: the
/// engine reports the exact missing file, which is the whole point of naming them
/// here instead of letting dlopen fail with a bare handle.
pub fn dlopen_libraries(runtime: &InstalledRuntime) -> Vec<String> {
    let lib_dir = runtime_lib_dir(runtime);
    let mut libraries = Vec::with_capacity(10);

    let jli = {
        let nested = lib_dir.join("jli").join("libjli.so");
        if nested.is_file() {
            nested
        } else {
            lib_dir.join("libjli.so")
        }
    };
    libraries.push(jli);

    let jvm = {
        let server = lib_dir.join("server").join("libjvm.so");
        if server.is_file() {
            server
        } else {
            lib_dir.join("client").join("libjvm.so")
        }
    };
    libraries.push(jvm);

    for name in [
        "libfreetype.so",
        "libverify.so",
        "libjava.so",
        "libnet.so",
        "libnio.so",
        "libawt.so",
        "libawt_headless.so",
        "libfontmanager.so",
    ] {
        libraries.push(lib_dir.join(name));
    }

    libraries
        .into_iter()
        .map(|path| path.to_string_lossy().to_string())
        .collect()
}

/// Exactly one directory: the runtime root, swept recursively by the executor.
pub fn dlopen_all_under(runtime: &InstalledRuntime) -> Vec<String> {
    vec![runtime.root.to_string_lossy().to_string()]
}

/// Every `*.so` below `root`, sorted. The old code used filesystem order, which
/// makes a failure impossible to reproduce; this is the sorted form.
pub fn sorted_so_files(root: &Path) -> Vec<String> {
    fn walk(dir: &Path, found: &mut Vec<String>) {
        let Ok(entries) = fs::read_dir(dir) else {
            return;
        };
        for entry in entries.flatten() {
            let path = entry.path();
            if path.is_dir() {
                walk(&path, found);
            } else if path.extension().map(|ext| ext == "so").unwrap_or(false) {
                found.push(path.to_string_lossy().to_string());
            }
        }
    }
    let mut found = Vec::new();
    walk(root, &mut found);
    found.sort();
    found
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlanAccount {
    pub username: String,
    pub uuid: String,
    /// The session's access token, when there is one. It is here so the plan is the
    /// single place a launch's arguments come from, preview and real launch alike: the
    /// preview path used to build the command line with a literal "0", which is a
    /// token-shaped lie. Redaction covers this value on its way into any report.
    #[serde(default)]
    pub access_token: String,
    pub token_substituted: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlanRenderer {
    pub id: String,
    pub plugin_path: Option<String>,
    pub egl_library: Option<String>,
    pub gl_library: Option<String>,
    pub driver: Option<String>,
}

/// What the platform supplies. Paths and device facts, never a launch decision.
#[derive(Debug, Clone)]
pub struct PlanInputs {
    pub launch_id: String,
    pub runtimes_root: PathBuf,
    pub device_total_ram_mb: u64,
    pub screen_width: u32,
    pub screen_height: u32,
    /// The launcher-wide resolution default, used to resolve an unset instance value.
    pub global_resolution_ratio: u32,
    /// The runtime this instance names, when it names one. `None` means "whatever the
    /// version asks for", which is the default and stays the default.
    pub java_runtime_override: Option<String>,
    /// Where the app's own libraries live. The renderer's EGL and GL libraries are
    /// opened by absolute path from here: the game process has no linker search path
    /// that would find them by bare name.
    pub native_library_dir: String,
    /// The app's cache directory, which becomes TMPDIR. Android has no /tmp, and
    /// java.io.tmpdir defaults to it: anything that extracts to a temp file fails
    /// with a message about the file rather than about the missing directory.
    /// The address quick play joins, from the instance config. One launch only.
    pub quick_play: Option<String>,
    pub tmp_dir: Option<String>,
    /// The app's files directory, which becomes HOME. Java resolves user.home from
    /// it, and 10.8.11 sets it for the same reason.
    pub home_dir: Option<String>,
    /// The instance's own render size, already resolved by the app: `Some` means
    /// this instance has a value and it wins over the global default. `None` keeps
    /// the target's own setting, which is what a caller that has no instance gets.
    pub resolution_ratio: Option<u32>,
    /// A fixed box for the instance's render size. `Some` only for the custom rule.
    pub custom_width: Option<u32>,
    pub custom_height: Option<u32>,
    pub assets_dir: String,
    pub natives_dir: String,
    pub lwjgl_natives_dir: String,
    pub lwjgl_version: String,
    pub resolv_conf: String,
    pub classpath: Vec<String>,
    pub renderer: PlanRenderer,
    pub account: PlanAccount,
    pub args: Vec<String>,
    pub env: BTreeMap<String, String>,
    pub runtime_bound_env: Vec<String>,
    /// Loaded after the runtime libraries and before the working directory
    /// changes. Today that is `libopenal.so` from the app's native library
    /// directory.
    pub engine_libraries: Vec<String>,
    /// Applied last: every library is loaded before the chdir, never the reverse.
    pub cwd: String,
    pub log_path: String,
    pub marker_dir: String,
    pub launch_record_path: String,
    pub jna_library_path: Option<String>,
    pub offline_account_login: bool,
    pub enable_touch_proxy: bool,
    pub fpe_emulator_mod_detected: bool,
    pub use_local_language: bool,
    pub has_vulkan_backend: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlanTargetRef {
    pub version_dir_name: String,
    pub game_home: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlanJava {
    pub home: String,
    pub runtime_name: String,
    pub is_jdk8: bool,
    pub arch: String,
    /// The runtime's library directory, from the pack layout. The loader searches it
    /// before any runtime library is opened, and the engine joins nothing.
    pub lib_dir: String,
    pub classpath: Vec<String>,
    pub jna_library_path: Option<String>,
    pub dlopen_libraries: Vec<String>,
    pub dlopen_all_under: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlanFiles {
    pub assets_dir: String,
    pub natives_dir: String,
    pub lwjgl_natives_dir: String,
    pub lwjgl_version: String,
    pub resolv_conf: String,
    pub merged_manifest_json: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlanDerived {
    pub offline_account_login: bool,
    pub enable_touch_proxy: bool,
    pub fpe_emulator_mod_detected: bool,
    pub use_local_language: bool,
    pub device_total_ram_mb: u64,
    pub screen_width: u32,
    pub screen_height: u32,
    pub has_vulkan_backend: bool,
    pub render_width: u32,
    pub render_height: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlanExec {
    pub args: Vec<String>,
    pub env: BTreeMap<String, String>,
    pub runtime_bound_env: Vec<String>,
    /// Loaded after the runtime libraries and before the working directory
    /// changes. Today that is `libopenal.so` from the app's native library
    /// directory.
    pub engine_libraries: Vec<String>,
    /// Applied last: every library is loaded before the chdir, never the reverse.
    pub cwd: String,
    pub log_path: String,
    pub marker_dir: String,
    pub launch_record_path: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LaunchPlan {
    pub schema_version: u32,
    pub launch_id: String,
    pub target: PlanTargetRef,
    pub java: PlanJava,
    pub files: PlanFiles,
    pub renderer: PlanRenderer,
    pub derived: PlanDerived,
    pub account: PlanAccount,
    pub exec: PlanExec,
}

/// The finished argument array: what the caller sent, plus the properties the launcher
/// itself must supply, plus a `java.library.path` that reaches the APK's library directory.
fn launcher_args(inputs: &PlanInputs) -> Vec<String> {
    let mut args = inputs.args.clone();
    for (key, value) in launcher_jvm_properties(inputs) {
        with_property(&mut args, &key, &value);
    }
    widen_java_library_path(&mut args, &inputs.native_library_dir);
    args
}

/// The APK's library directory has to be on `java.library.path` as well as in the
/// properties: LWJGL reads the properties, and everything else (JNA, the game's own
/// `System.loadLibrary`, the freetype and spvc loads) reads the path.
fn widen_java_library_path(args: &mut Vec<String>, native_library_dir: &str) {
    let lib_dir = native_library_dir.trim_end_matches('/');
    if lib_dir.is_empty() {
        return;
    }
    let flag = "-Djava.library.path=";
    match args.iter().position(|arg| arg.starts_with(flag)) {
        Some(index) => {
            let existing = args[index][flag.len()..].to_string();
            if !existing.split(':').any(|entry| entry == lib_dir) {
                args[index] = format!("{flag}{existing}:{lib_dir}");
            }
        }
        None => {
            let at = if args.is_empty() { 0 } else { 1 };
            args.insert(at, format!("{flag}{lib_dir}"));
        }
    }
}

/// The environment: ours first, the caller's next so it still wins, the renderer's last.
fn launcher_env(inputs: &PlanInputs, java_home: &str) -> BTreeMap<String, String> {
    let java_home = if java_home.is_empty() { None } else { Some(java_home) };
    let mut env = launcher_environment(inputs, java_home);
    for (key, value) in &inputs.env {
        env.insert(key.clone(), value.clone());
    }
    renderer_environment(&inputs.renderer, &env, &inputs.native_library_dir)
}

/// The JVM properties the launcher itself must supply, and the one it must fix up.
///
/// 10.8.11 sets six `-Dorg.lwjgl.*.libname` properties because LWJGL 3.4 resolves its
/// natives through them; without them it looks for `liblwjgl.so`, `libglfw.so` and
/// `libSDL3.so` by default name in `java.library.path`, which in this plan is the
/// instance's vanilla natives folder and holds none of them. The five AWT stub properties
/// are the same story for the cacio classes the runtime carries.
///
/// `java.library.path` is widened rather than replaced: the APK's own library directory is
/// where the vendored natives unpack, and everything that is not LWJGL resolves through the
/// path rather than through a property.
fn launcher_jvm_properties(inputs: &PlanInputs) -> Vec<(String, String)> {
    let lib_dir = inputs.native_library_dir.trim_end_matches('/');
    let mut properties: Vec<(String, String)> = Vec::with_capacity(13);
    // The device's own Vulkan loader, by name: it is in /system/lib64, not in the APK.
    properties.push(("org.lwjgl.vulkan.libname".into(), "libvulkan.so".into()));
    if !lib_dir.is_empty() {
        properties.push(("org.lwjgl.opengl.libname".into(), format!("{lib_dir}/liblwjgl.so")));
        properties.push(("org.lwjgl.openal.libname".into(), format!("{lib_dir}/libopenal.so")));
        properties.push(("org.lwjgl.sdl.libname".into(), format!("{lib_dir}/libSDL3.so")));
        properties.push(("org.lwjgl.freetype.libname".into(), format!("{lib_dir}/libfreetype.so")));
        // LWJGL 3.4 resolves the libraries it has no explicit property for through this,
        // and `spvc` below is one of them: a soname, not a path.
        properties.push(("org.lwjgl.librarypath".into(), lib_dir.to_string()));
    }
    properties.push(("org.lwjgl.spvc.libname".into(), "spirv-cross-c-shared".into()));
    // We have no jemalloc for our LWJGL, so keep it from logging about the attempt.
    properties.push(("org.lwjgl.system.allocator".into(), "system".into()));
    properties.push(("java.awt.headless".into(), "false".into()));
    properties.push(("awt.toolkit".into(), "net.java.openjdk.cacio.ctc.CTCToolkit".into()));
    properties.push(("java.awt.graphicsenv".into(), "net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment".into()));
    properties.push(("cacio.managed.screensize".into(), format!("{}x{}", inputs.screen_width, inputs.screen_height)));
    properties.push(("cacio.font.fontmanager".into(), "sun.awt.X11FontManager".into()));
    properties.push(("cacio.font.fontscaler".into(), "sun.font.FreetypeFontScaler".into()));
    properties.push(("swing.defaultlaf".into(), "javax.swing.plaf.nimbus.NimbusLookAndFeel".into()));
    properties
}

/// Put a property on the command line, replacing whatever the caller put there, right after
/// the java binary so the game's own arguments keep their order.
///
/// Replacing rather than skipping is what 10.8.11 does: the version JSON carries a
/// `-Dorg.lwjgl.opengl.libname` pointing at a desktop Linux build of LWJGL that cannot load
/// on Android, and a `-Dorg.lwjgl.freetype.libname` pointing at a freetype older than the one
/// the game needs. Letting either through is a launch that dies inside the first native call.
fn with_property(args: &mut Vec<String>, key: &str, value: &str) {
    let flag = format!("-D{key}=");
    args.retain(|arg| !arg.starts_with(&flag));
    let property = format!("-D{key}={value}");
    let at = if args.is_empty() { 0 } else { 1 };
    args.insert(at, property);
}

/// The environment 10.8.11 sets for the game process and this plan did not.
///
/// `ALSOFT_DRIVERS=opensl` first: without it OpenAL-soft does not choose the OpenSL
/// backend and the game ends up with no audio device, which reads like anything but an
/// environment problem. `TMPDIR` next, for the reason on [PlanInputs::tmp_dir].
///
/// `LD_LIBRARY_PATH` is deliberately absent: the engine's own `RuntimeLoader` sets it from
/// the runtime's directories and the platform prepends the APK's library directory to it, so
/// a value here would be a second source for one variable, which the engine refuses by name.
fn launcher_environment(inputs: &PlanInputs, java_home: Option<&str>) -> BTreeMap<String, String> {
    let mut env: BTreeMap<String, String> = BTreeMap::new();
    env.insert("ALSOFT_DRIVERS".into(), "opensl".into());
    env.insert("AWTSTUB_WIDTH".into(), inputs.screen_width.to_string());
    env.insert("AWTSTUB_HEIGHT".into(), inputs.screen_height.to_string());
    if let Some(tmp) = inputs.tmp_dir.as_deref().filter(|value| !value.is_empty()) {
        env.insert("TMPDIR".into(), tmp.to_string());
    }
    if let Some(home) = inputs.home_dir.as_deref().filter(|value| !value.is_empty()) {
        env.insert("HOME".into(), home.to_string());
    }
    if let Some(home) = java_home.filter(|value| !value.is_empty()) {
        env.insert("JAVA_HOME".into(), home.to_string());
        env.insert("PATH".into(), format!("{home}/bin:/system/bin:/system/xbin"));
    }
    env
}

fn renderer_environment(
    renderer: &PlanRenderer,
    supplied: &BTreeMap<String, String>,
    native_dir: &str,
) -> BTreeMap<String, String> {
    let mut env = supplied.clone();
    let mut put = |key: &str, value: String| {
        env.entry(key.to_string()).or_insert(value);
    };
    put("POJAV_RENDERER", renderer.id.clone());
    if let Some(spec) = renderer_spec(&renderer.id) {
        put("POJAVEXEC_EGL", spec.egl_library.to_string());
        put("LIBGL_EGL", spec.wrapped_egl.to_string());
        put("SDL_OPENGL_LIBRARY", spec.gl_library.to_string());
        put("LIBGL_ES", spec.gles_major.to_string());
        if !native_dir.is_empty() {
            // Absolute paths for the two that are opened by name: the game process
            // resolves them from the app's own library directory.
            put(
                "SDL_EGL_LIBRARY",
                format!("{native_dir}/{}", spec.egl_library),
            );
            put("POJAV_NATIVEDIR", native_dir.to_string());
        }
    }
    env
}

/// Assemble the plan. The merged manifest is serialised here with
/// `inheritsFrom` removed, because the engine would otherwise look for a parent
/// folder that this instance does not have.
pub fn build_plan(
    target: &LaunchTarget,
    merged: &VersionJson,
    inputs: &PlanInputs,
) -> Result<LaunchPlan, PlanError> {
    if merged.main_class.as_deref().unwrap_or("").is_empty() {
        return Err(PlanError::NoMainClass);
    }

    let runtimes = discover_runtimes(&inputs.runtimes_root);
    let required = required_java_major(merged);
    let runtime = match &inputs.java_runtime_override {
        Some(named) if !named.trim().is_empty() => runtimes
            .iter()
            .find(|runtime| &runtime.manifest.id == named)
            .ok_or_else(|| PlanError::UnknownRuntime {
                named: named.clone(),
                available: runtimes
                    .iter()
                    .map(|runtime| runtime.manifest.id.clone())
                    .collect(),
            })?,
        _ => select_runtime(&runtimes, required)?,
    };

    let mut stripped = merged.clone();
    stripped.inherits_from = None;
    let merged_manifest_json =
        serde_json::to_string(&stripped).map_err(|error| PlanError::Json(error.to_string()))?;

    // The render size is the instance's, not the launcher's: a per-instance value
    // that the plan silently replaced with the global default would be worse than
    // not offering the setting. The caller's resolved values win; the target's own
    // settings are the fallback, and the rule itself (percentage or custom box) is
    // resolved inside render_size so the arithmetic lives in one place.
    let mut render_settings = target.settings.clone();
    if let Some(ratio) = inputs.resolution_ratio {
        render_settings.resolution_ratio = ratio;
    }
    if inputs.custom_width.is_some() {
        render_settings.custom_width = inputs.custom_width;
    }
    if inputs.custom_height.is_some() {
        render_settings.custom_height = inputs.custom_height;
    }
    let (render_width, render_height) = render_settings.render_size(
        inputs.screen_width,
        inputs.screen_height,
        inputs.global_resolution_ratio,
    );

    Ok(LaunchPlan {
        schema_version: SCHEMA_VERSION,
        launch_id: inputs.launch_id.clone(),
        target: PlanTargetRef {
            version_dir_name: target.version_dir_name.clone(),
            game_home: target.game_home.clone(),
        },
        java: PlanJava {
            home: runtime.java_home().to_string_lossy().to_string(),
            runtime_name: runtime.manifest.id.clone(),
            is_jdk8: runtime.manifest.jdk8,
            arch: runtime.manifest.arch.clone(),
            lib_dir: runtime_lib_dir(runtime).to_string_lossy().to_string(),
            classpath: inputs.classpath.clone(),
            jna_library_path: inputs.jna_library_path.clone(),
            dlopen_libraries: dlopen_libraries(runtime),
            dlopen_all_under: dlopen_all_under(runtime),
        },
        files: PlanFiles {
            assets_dir: inputs.assets_dir.clone(),
            natives_dir: inputs.natives_dir.clone(),
            lwjgl_natives_dir: inputs.lwjgl_natives_dir.clone(),
            lwjgl_version: inputs.lwjgl_version.clone(),
            resolv_conf: inputs.resolv_conf.clone(),
            merged_manifest_json,
        },
        renderer: inputs.renderer.clone(),
        derived: PlanDerived {
            offline_account_login: inputs.offline_account_login,
            enable_touch_proxy: inputs.enable_touch_proxy,
            fpe_emulator_mod_detected: inputs.fpe_emulator_mod_detected,
            use_local_language: inputs.use_local_language,
            device_total_ram_mb: inputs.device_total_ram_mb,
            screen_width: inputs.screen_width,
            screen_height: inputs.screen_height,
            has_vulkan_backend: inputs.has_vulkan_backend,
            render_width,
            render_height,
        },
        account: inputs.account.clone(),
        exec: PlanExec {
            args: launcher_args(&inputs),
            env: launcher_env(&inputs, runtime.java_home().to_string_lossy().as_ref()),
            runtime_bound_env: inputs.runtime_bound_env.clone(),
            engine_libraries: inputs.engine_libraries.clone(),
            cwd: inputs.cwd.clone(),
            log_path: inputs.log_path.clone(),
            marker_dir: inputs.marker_dir.clone(),
            launch_record_path: inputs.launch_record_path.clone(),
        },
    })
}

#[cfg(test)]
mod clock_tests {
    use super::{civil_from_days, now_rfc3339};

    #[test]
    fn the_stamp_is_rfc3339_utc() {
        let stamp = now_rfc3339();
        assert_eq!(stamp.len(), 20, "{stamp}");
        assert!(stamp.ends_with('Z'), "{stamp}");
        assert_eq!(&stamp[4..5], "-");
        assert_eq!(&stamp[10..11], "T");
    }

    #[test]
    fn civil_dates_land_where_they_should() {
        assert_eq!(civil_from_days(0), (1970, 1, 1));
        assert_eq!(civil_from_days(20_454), (2026, 1, 1));
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn temp_root(name: &str) -> PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-plan-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&path);
        fs::create_dir_all(&path).unwrap();
        path
    }

    fn install_runtime(root: &Path, id: &str, major: u32, jdk8: bool, manifest: bool) {
        let dir = root.join(id);
        fs::create_dir_all(&dir).unwrap();
        if manifest {
            let mut file = fs::File::create(dir.join(RUNTIME_MANIFEST)).unwrap();
            write!(
                file,
                r#"{{"id":"{id}","java_major":{major},"arch":"aarch64","jdk8":{jdk8},"source":"test"}}"#
            )
            .unwrap();
        }
        fs::create_dir_all(dir.join("bin")).unwrap();
        if jdk8 {
            fs::create_dir_all(dir.join("jre/bin")).unwrap();
        }
    }

    fn target() -> LaunchTarget {
        let mut config = sindbad_instance::InstanceConfig::create("لعبة", "26.4.1", 3000, "").unwrap();
        config.version_dir_name = sindbad_instance::slug("لعبة");
        let layout = sindbad_instance::InstanceLayout::new("/data/instances/لعبة");
        config.launch_target(&layout, sindbad_instance::VersionType::Release, 100)
    }

    fn version_json() -> VersionJson {
        VersionJson::parse(
            r#"{"id":"26.4.1","type":"release","mainClass":"net.minecraft.client.main.Main","javaVersion":{"majorVersion":21},"inheritsFrom":"26.4","libraries":[]}"#,
        )
        .unwrap()
    }

    fn inputs(runtimes_root: PathBuf) -> PlanInputs {
        PlanInputs {
            launch_id: "launch-1".to_string(),
            runtimes_root,
            device_total_ram_mb: 3000,
            screen_width: 2400,
            screen_height: 1080,
            global_resolution_ratio: 100,
            java_runtime_override: None,
            native_library_dir: "/data/app/lib/x86_64".to_string(),
            quick_play: None,
            tmp_dir: Some("/data/app/cache".to_string()),
            home_dir: Some("/data/app/files".to_string()),
            resolution_ratio: None,
            custom_width: None,
            custom_height: None,
            assets_dir: "/i/minecraft/assets".to_string(),
            natives_dir: "/i/minecraft/natives/لعبة".to_string(),
            lwjgl_natives_dir: "/i/lwjgl/3.4.3".to_string(),
            lwjgl_version: "3.4.3".to_string(),
            resolv_conf: "/i/minecraft/resolv.conf".to_string(),
            classpath: vec!["/i/a.jar".to_string()],
            renderer: PlanRenderer {
                id: "egl".to_string(),
                plugin_path: None,
                egl_library: None,
                gl_library: None,
                driver: None,
            },
            account: PlanAccount {
                username: "Moza".to_string(),
                uuid: "uuid".to_string(),
                access_token: "test-token".to_string(),
                token_substituted: true,
            },
            args: vec!["-Xmx1024M".to_string(), "net.minecraft.client.main.Main".to_string()],
            env: BTreeMap::from([("SINDBAD_LAUNCH_MARKERS".to_string(), "/m".to_string())]),
            runtime_bound_env: vec!["LD_LIBRARY_PATH".to_string()],
            engine_libraries: vec!["/data/app/lib/arm64/libopenal.so".to_string()],
            cwd: "/i/minecraft".to_string(),
            log_path: "/i/logs/latest.log".to_string(),
            marker_dir: "/i/markers".to_string(),
            launch_record_path: "/i/launch.json".to_string(),
            jna_library_path: Some("/i/jna".to_string()),

            offline_account_login: false,
            enable_touch_proxy: true,
            fpe_emulator_mod_detected: false,
            use_local_language: true,
            has_vulkan_backend: false,
        }
    }

    /// The launcher's own properties are not suggestions. The version JSON carries a
    /// `-Dorg.lwjgl.opengl.libname` pointing at the desktop Linux build of LWJGL that the
    /// instance downloaded, which cannot load on Android: 10.8.11 purges it, and this plan
    /// replaces it. A property that is only added when absent is the same bug with a
    /// quieter symptom.
    #[test]
    fn the_launcher_properties_replace_the_ones_the_version_carries() {
        let root = temp_root("launcher-properties");
        install_runtime(&root, "jre21", 21, false, true);
        let mut i = inputs(root.clone());
        i.args = vec![
            "-Dorg.lwjgl.opengl.libname=/i/natives/liblwjgl.so".to_string(),
            "-Djava.library.path=/i/natives".to_string(),
            "net.minecraft.client.main.Main".to_string(),
        ];
        let plan = build_plan(&target(), &version_json(), &i).unwrap();
        let args = &plan.exec.args;
        let has = |arg: &str| args.iter().any(|a| a == arg);

        assert!(
            has("-Dorg.lwjgl.opengl.libname=/data/app/lib/x86_64/liblwjgl.so"),
            "{args:?}"
        );
        assert!(!has("-Dorg.lwjgl.opengl.libname=/i/natives/liblwjgl.so"), "{args:?}");
        assert!(has("-Dorg.lwjgl.openal.libname=/data/app/lib/x86_64/libopenal.so"), "{args:?}");
        assert!(has("-Dorg.lwjgl.sdl.libname=/data/app/lib/x86_64/libSDL3.so"), "{args:?}");
        assert!(has("-Dorg.lwjgl.freetype.libname=/data/app/lib/x86_64/libfreetype.so"), "{args:?}");
        assert!(has("-Dorg.lwjgl.vulkan.libname=libvulkan.so"), "{args:?}");
        assert!(has("-Dorg.lwjgl.spvc.libname=spirv-cross-c-shared"), "{args:?}");
        assert!(has("-Dorg.lwjgl.librarypath=/data/app/lib/x86_64"), "{args:?}");
        // Both: LWJGL reads the property, everything else (JNA, the game's own loads)
        // reads the path, and the game's own value is widened rather than dropped.
        assert!(has("-Djava.library.path=/i/natives:/data/app/lib/x86_64"), "{args:?}");
        // The five the AWT stub reads.
        assert!(has("-Djava.awt.headless=false"), "{args:?}");
        assert!(has("-Dcacio.managed.screensize=2400x1080"), "{args:?}");
        assert!(has("-Dcacio.font.fontmanager=sun.awt.X11FontManager"), "{args:?}");
        assert!(has("-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler"), "{args:?}");
        assert!(has("-Dswing.defaultlaf=javax.swing.plaf.nimbus.NimbusLookAndFeel"), "{args:?}");
        // The game's own arguments keep their order and their number.
        assert_eq!(args.last().map(String::as_str), Some("net.minecraft.client.main.Main"));
        fs::remove_dir_all(&root).unwrap();
    }

    /// The environment the game process needs, and the one value it must not be given
    /// twice: the engine sets `LD_LIBRARY_PATH` from the runtime and the platform adds the
    /// APK's library directory to it, so a plan that also carries it is refused by name.
    #[test]
    fn the_launcher_environment_reaches_the_game_process() {
        let root = temp_root("launcher-env");
        install_runtime(&root, "jre21", 21, false, true);
        let plan = build_plan(&target(), &version_json(), &inputs(root.clone())).unwrap();
        let env = &plan.exec.env;

        assert_eq!(env.get("ALSOFT_DRIVERS").map(String::as_str), Some("opensl"));
        assert_eq!(env.get("TMPDIR").map(String::as_str), Some("/data/app/cache"));
        assert_eq!(env.get("HOME").map(String::as_str), Some("/data/app/files"));
        assert_eq!(env.get("AWTSTUB_WIDTH").map(String::as_str), Some("2400"));
        assert_eq!(env.get("AWTSTUB_HEIGHT").map(String::as_str), Some("1080"));
        let path = env.get("PATH").expect("PATH");
        assert!(path.ends_with("/bin:/system/bin:/system/xbin"), "{path}");
        assert_eq!(env.get("LD_LIBRARY_PATH"), None);
        // The caller's own environment still wins over the launcher's.
        assert_eq!(env.get("SINDBAD_LAUNCH_MARKERS").map(String::as_str), Some("/m"));
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_directory_without_a_runtime_manifest_is_not_installed() {
        let root = temp_root("discover");
        install_runtime(&root, "jre21", 21, false, true);
        install_runtime(&root, "jre17", 17, false, false);
        let found = discover_runtimes(&root);
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].manifest.id, "jre21");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_exact_major_wins_and_the_highest_is_the_fallback() {
        let root = temp_root("select");
        install_runtime(&root, "jre8", 8, true, true);
        install_runtime(&root, "jre17", 17, false, true);
        install_runtime(&root, "jre21", 21, false, true);
        let found = discover_runtimes(&root);

        assert_eq!(select_runtime(&found, 17).unwrap().manifest.id, "jre17");
        assert_eq!(select_runtime(&found, 25).unwrap().manifest.id, "jre21");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn no_runtime_names_what_is_missing_and_what_is_there() {
        let root = temp_root("missing");
        install_runtime(&root, "jre17", 17, false, true);
        let found = discover_runtimes(&root);
        let error = select_runtime(&[], 21).unwrap_err();
        assert!(error.to_string().contains("no Java 21 runtime"));
        assert!(error.to_string().contains("none"));
        let error_with_some = select_runtime(&found, 21).unwrap();
        assert_eq!(error_with_some.manifest.java_major, 17);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_jdk8_runtime_resolves_java_home_to_its_jre_child() {
        let root = temp_root("jdk8");
        install_runtime(&root, "jre8", 8, true, true);
        install_runtime(&root, "jre21", 21, false, true);
        let found = discover_runtimes(&root);
        let jdk8 = select_runtime(&found, 8).unwrap();
        assert!(jdk8.java_home().ends_with("jre8/jre"));
        assert!(jdk8.java_binary().ends_with("jre8/jre/bin/java"));
        let modern = select_runtime(&found, 21).unwrap();
        assert!(modern.java_home().ends_with("jre21"));
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_plan_carries_the_schema_fields_and_the_merged_manifest() {
        let root = temp_root("plan");
        install_runtime(&root, "jre21", 21, false, true);
        let plan = build_plan(&target(), &version_json(), &inputs(root.clone())).unwrap();

        assert_eq!(plan.schema_version, SCHEMA_VERSION);
        assert_eq!(plan.launch_id, "launch-1");
        assert_eq!(plan.target.version_dir_name, "لعبة");
        assert_eq!(plan.java.runtime_name, "jre21");
        assert!(plan.java.home.ends_with("jre21"));
        assert!(!plan.java.is_jdk8);
        // The instance was created on a 3 GB device, so it stores the 80% default.
        assert_eq!(plan.derived.render_width, 1920);
        assert_eq!(plan.derived.render_height, 864);
        assert_eq!(plan.files.lwjgl_version, "3.4.3");

        // The parent pointer must be gone: this instance has no parent folder.
        assert!(!plan.files.merged_manifest_json.contains("inheritsFrom"));
        assert!(plan.files.merged_manifest_json.contains("net.minecraft.client.main.Main"));

        let json = serde_json::to_value(&plan).unwrap();
        for key in [
            "schema_version",
            "launch_id",
            "target",
            "java",
            "files",
            "renderer",
            "derived",
            "account",
            "exec",
        ] {
            assert!(json.get(key).is_some(), "missing {key}");
        }
        assert_eq!(json["exec"]["runtime_bound_env"][0], "LD_LIBRARY_PATH");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_per_instance_ratio_the_app_resolved_reaches_the_render_size() {
        let root = temp_root("ratio");
        install_runtime(&root, "jre21", 21, false, true);
        let mut i = inputs(root.clone());
        // The instance stores 80% from the first-run profile and the launcher-wide
        // default is 100. The person chose 60 for this instance, so 60 is what the
        // plan must carry: neither of the other two numbers may win.
        i.resolution_ratio = Some(60);
        let plan = build_plan(&target(), &version_json(), &i).unwrap();
        assert_eq!(plan.derived.render_width, 1440);
        assert_eq!(plan.derived.render_height, 648);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_custom_box_is_the_render_size_the_plan_carries() {
        let root = temp_root("custom");
        install_runtime(&root, "jre21", 21, false, true);
        let mut t = target();
        t.settings.resolution_rule = sindbad_instance::ResolutionRule::Custom;
        let mut i = inputs(root.clone());
        i.custom_width = Some(800);
        i.custom_height = Some(480);
        let plan = build_plan(&t, &version_json(), &i).unwrap();
        assert_eq!(plan.derived.render_width, 800);
        assert_eq!(plan.derived.render_height, 480);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn without_an_instance_value_the_global_default_still_applies() {
        let root = temp_root("global");
        install_runtime(&root, "jre21", 21, false, true);
        let mut t = target();
        // An unresolved 0 is "follow the launcher-wide setting", which is what an
        // instance created before the setting existed carries.
        t.settings.resolution_ratio = 0;
        let mut i = inputs(root.clone());
        i.global_resolution_ratio = 50;
        let plan = build_plan(&t, &version_json(), &i).unwrap();
        assert_eq!(plan.derived.render_width, 1200);
        assert_eq!(plan.derived.render_height, 540);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_plan_hands_the_renderer_its_egl() {
        let root = temp_root("renderer-env");
        install_runtime(&root, "jre21", 21, false, true);
        let mut i = inputs(root.clone());
        i.renderer.id = "ltw".to_string();
        i.native_library_dir = "/data/app/lib/x86_64".to_string();
        i.tmp_dir = Some("/data/app/cache".to_string());
        i.home_dir = Some("/data/app/files".to_string());
        let plan = build_plan(&target(), &version_json(), &i).unwrap();

        // Without these the renderer never gets an EGL handle: mojoexec is handed the
        // wrapped EGL by name, and the bridge asks for the ES version the renderer
        // declares. This is the difference between a context and a black screen.
        assert_eq!(plan.exec.env.get("POJAV_RENDERER").map(String::as_str), Some("ltw"));
        assert_eq!(plan.exec.env.get("POJAVEXEC_EGL").map(String::as_str), Some("libltw.so"));
        assert_eq!(plan.exec.env.get("LIBGL_EGL").map(String::as_str), Some("libEGL.so"));
        assert_eq!(plan.exec.env.get("LIBGL_ES").map(String::as_str), Some("3"));
        assert_eq!(
            plan.exec.env.get("SDL_EGL_LIBRARY").map(String::as_str),
            Some("/data/app/lib/x86_64/libltw.so")
        );
        assert_eq!(
            plan.exec.env.get("POJAV_NATIVEDIR").map(String::as_str),
            Some("/data/app/lib/x86_64")
        );
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_renderer_value_the_caller_supplied_is_not_replaced() {
        let root = temp_root("renderer-env-supplied");
        install_runtime(&root, "jre21", 21, false, true);
        let mut i = inputs(root.clone());
        i.renderer.id = "ltw".to_string();
        i.env.insert("LIBGL_EGL".to_string(), "/tmp/libEGL_under_test.so".to_string());
        let plan = build_plan(&target(), &version_json(), &i).unwrap();
        assert_eq!(
            plan.exec.env.get("LIBGL_EGL").map(String::as_str),
            Some("/tmp/libEGL_under_test.so")
        );
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn an_instance_that_names_its_runtime_gets_that_runtime() {
        let root = temp_root("java-override");
        install_runtime(&root, "jre17", 17, false, true);
        install_runtime(&root, "jre21", 21, false, true);
        let mut i = inputs(root.clone());
        // The version asks for 21; the instance names 17.
        i.java_runtime_override = Some("jre17".to_string());
        let plan = build_plan(&target(), &version_json(), &i).unwrap();
        assert_eq!(plan.java.runtime_name, "jre17");
        assert!(plan.java.home.ends_with("jre17"));
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_named_runtime_that_is_not_installed_is_refused_by_name() {
        let root = temp_root("java-override-missing");
        install_runtime(&root, "jre21", 21, false, true);
        let mut i = inputs(root.clone());
        i.java_runtime_override = Some("jre8".to_string());
        let error = build_plan(&target(), &version_json(), &i).unwrap_err();
        let text = error.to_string();
        // Silently starting a different Java than the one the person chose is the bug
        // this refusal exists for, so the message has to name both sides.
        assert!(text.contains("jre8"), "{text}");
        assert!(text.contains("jre21"), "{text}");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_version_without_a_declared_java_version_asks_for_8() {
        let version = VersionJson::parse(r#"{"id":"1.12.2","mainClass":"x"}"#).unwrap();
        assert_eq!(required_java_major(&version), DEFAULT_JAVA_MAJOR);
    }

    #[test]
    fn a_plan_without_a_runtime_fails_with_a_named_error() {
        let root = temp_root("empty");
        let error = build_plan(&target(), &version_json(), &inputs(root.clone())).unwrap_err();
        assert!(matches!(error, PlanError::NoRuntime { required: 21, .. }));
        fs::remove_dir_all(&root).unwrap();
    }
}

#[cfg(test)]
mod dlopen_tests {
    use super::*;
    use std::io::Write;

    fn target() -> LaunchTarget {
        let mut config =
            sindbad_instance::InstanceConfig::create("لعبة", "26.4.1", 3000, "").unwrap();
        config.version_dir_name = sindbad_instance::slug("لعبة");
        let layout = sindbad_instance::InstanceLayout::new("/data/instances/لعبة");
        config.launch_target(&layout, sindbad_instance::VersionType::Release, 100)
    }

    fn version_json() -> VersionJson {
        VersionJson::parse(
            r#"{"id":"26.4.1","mainClass":"net.minecraft.client.main.Main","javaVersion":{"majorVersion":21},"libraries":[]}"#,
        )
        .unwrap()
    }

    fn inputs(runtimes_root: PathBuf) -> PlanInputs {
        PlanInputs {
            launch_id: "launch-1".to_string(),
            runtimes_root,
            device_total_ram_mb: 3000,
            screen_width: 2400,
            screen_height: 1080,
            global_resolution_ratio: 100,
            java_runtime_override: None,
            native_library_dir: "/data/app/lib/x86_64".to_string(),
            quick_play: None,
            tmp_dir: Some("/data/app/cache".to_string()),
            home_dir: Some("/data/app/files".to_string()),
            resolution_ratio: None,
            custom_width: None,
            custom_height: None,
            assets_dir: "/i/assets".to_string(),
            natives_dir: "/i/natives".to_string(),
            lwjgl_natives_dir: "/i/lwjgl".to_string(),
            lwjgl_version: "3.4.3".to_string(),
            resolv_conf: "/i/resolv.conf".to_string(),
            classpath: vec!["/i/a.jar".to_string()],
            renderer: PlanRenderer {
                id: "egl".to_string(),
                plugin_path: None,
                egl_library: None,
                gl_library: None,
                driver: None,
            },
            account: PlanAccount {
                username: "Moza".to_string(),
                uuid: "uuid".to_string(),
                access_token: "test-token".to_string(),
                token_substituted: true,
            },
            args: vec!["-Xmx1024M".to_string()],
            env: BTreeMap::new(),
            runtime_bound_env: vec!["LD_LIBRARY_PATH".to_string()],
            engine_libraries: vec!["/data/app/lib/arm64/libopenal.so".to_string()],
            cwd: "/i".to_string(),
            log_path: "/i/logs/latest.log".to_string(),
            marker_dir: "/i/markers".to_string(),
            launch_record_path: "/i/launch.json".to_string(),
            jna_library_path: Some("/i/jna".to_string()),
            offline_account_login: false,
            enable_touch_proxy: true,
            fpe_emulator_mod_detected: false,
            use_local_language: true,
            has_vulkan_backend: false,
        }
    }

    fn root(name: &str) -> PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-dlopen-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&path);
        fs::create_dir_all(&path).unwrap();
        path
    }

    fn runtime(root: &Path, id: &str, major: u32, arch: &str, jdk8: bool) -> InstalledRuntime {
        let dir = root.join(id);
        fs::create_dir_all(&dir).unwrap();
        let mut file = fs::File::create(dir.join(RUNTIME_MANIFEST)).unwrap();
        write!(
            file,
            r#"{{"id":"{id}","java_major":{major},"arch":"{arch}","jdk8":{jdk8}}}"#
        )
        .unwrap();
        InstalledRuntime {
            manifest: RuntimeManifest {
                id: id.to_string(),
                java_major: major,
                arch: arch.to_string(),
                jdk8,
                pack_sha256: None,
                installed_at: None,
                source: None,
                warnings: Vec::new(),
            },
            root: dir,
        }
    }

    fn touch(path: &Path) {
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        fs::File::create(path).unwrap();
    }

    fn flat_root(name: &str, id: &str, major: u32) -> PathBuf {
        let mut root = std::env::temp_dir();
        root.push(format!("sindbad-plan-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&root);
        let dir = root.join(id);
        fs::create_dir_all(&dir).unwrap();
        let mut manifest = fs::File::create(dir.join(RUNTIME_MANIFEST)).unwrap();
        write!(
            manifest,
            r#"{{"id":"{id}","java_major":{major},"arch":"x86_64","jdk8":false,"source":"test"}}"#
        )
        .unwrap();
        root
    }

    #[test]
    fn a_pack_with_a_flat_lib_directory_resolves_to_it() {
        let root = flat_root("flatlib", "jre25", 25);
        let dir = root.join("jre25");
        fs::create_dir_all(dir.join("lib/server")).unwrap();
        fs::write(dir.join("lib/libjli.so"), b"x").unwrap();
        fs::write(dir.join("lib/server/libjvm.so"), b"x").unwrap();

        let runtime = discover_runtimes(&root)
            .into_iter()
            .find(|runtime| runtime.manifest.id == "jre25")
            .expect("the runtime is installed");

        // Our packs have no lib/<arch> directory, so the fallback is the answer.
        assert_eq!(runtime_lib_dir(&runtime), dir.join("lib"));

        let libraries = dlopen_libraries(&runtime);
        assert_eq!(libraries[0], dir.join("lib/libjli.so").to_string_lossy());
        assert_eq!(libraries[1], dir.join("lib/server/libjvm.so").to_string_lossy());
    }

    #[test]
    fn the_lib_dir_is_lib_plus_the_arch_and_jre_for_jdk8() {
        let base = root("libdir");
        let modern = runtime(&base, "jre21", 21, "aarch64", false);
        fs::create_dir_all(modern.root.join("lib/aarch64")).unwrap();
        assert!(runtime_lib_dir(&modern).ends_with("jre21/lib/aarch64"));

        let eight = runtime(&base, "jre8", 8, "aarch64", true);
        fs::create_dir_all(eight.root.join("jre/lib/aarch64")).unwrap();
        assert!(runtime_lib_dir(&eight).ends_with("jre8/jre/lib/aarch64"));
        fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn x86_prefers_the_i386_directory_and_an_unknown_arch_falls_back_to_lib() {
        let base = root("arch");
        let x86 = runtime(&base, "jre8", 8, "x86", false);
        fs::create_dir_all(x86.root.join("lib/i386")).unwrap();
        assert!(runtime_lib_dir(&x86).ends_with("jre8/lib/i386"));

        let odd = runtime(&base, "jre17", 17, "sparc", false);
        fs::create_dir_all(odd.root.join("lib")).unwrap();
        assert!(runtime_lib_dir(&odd).ends_with("jre17/lib"));
        fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn the_dlopen_order_is_the_contract_order() {
        let base = root("order");
        let rt = runtime(&base, "jre21", 21, "aarch64", false);
        let lib = rt.root.join("lib/aarch64");
        fs::create_dir_all(&lib).unwrap();
        touch(&lib.join("jli/libjli.so"));
        touch(&lib.join("server/libjvm.so"));

        let list = dlopen_libraries(&rt);
        assert_eq!(list.len(), 10);
        assert!(list[0].ends_with("lib/aarch64/jli/libjli.so"), "{}", list[0]);
        assert!(list[1].ends_with("lib/aarch64/server/libjvm.so"), "{}", list[1]);
        for (index, name) in [
            "libfreetype.so",
            "libverify.so",
            "libjava.so",
            "libnet.so",
            "libnio.so",
            "libawt.so",
            "libawt_headless.so",
            "libfontmanager.so",
        ]
        .iter()
        .enumerate()
        {
            assert!(list[index + 2].ends_with(name), "{}", list[index + 2]);
        }
        fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn a_flat_runtime_uses_the_flat_paths_and_client_vm() {
        let base = root("flat");
        let rt = runtime(&base, "jre8", 8, "arm", true);
        let lib = rt.root.join("jre/lib/arm");
        fs::create_dir_all(&lib).unwrap();
        touch(&lib.join("libjli.so"));
        let list = dlopen_libraries(&rt);
        assert!(list[0].ends_with("jre/lib/arm/libjli.so"));
        assert!(list[1].ends_with("jre/lib/arm/client/libjvm.so"));
        fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn one_sweep_directory_and_a_sorted_so_list() {
        let base = root("sweep");
        let rt = runtime(&base, "jre21", 21, "aarch64", false);
        touch(&rt.root.join("lib/aarch64/libjava.so"));
        touch(&rt.root.join("lib/aarch64/jli/libjli.so"));
        touch(&rt.root.join("lib/aarch64/notes.txt"));

        assert_eq!(dlopen_all_under(&rt), vec![rt.root.to_string_lossy().to_string()]);

        let files = sorted_so_files(&rt.root);
        assert_eq!(files.len(), 2);
        let mut sorted = files.clone();
        sorted.sort();
        assert_eq!(files, sorted);
        fs::remove_dir_all(&base).unwrap();
    }

    #[test]
    fn the_plan_carries_the_runtime_libraries_and_the_engine_library() {
        let base = root("plan");
        let rt = runtime(&base, "jre21", 21, "aarch64", false);
        fs::create_dir_all(rt.root.join("lib/aarch64")).unwrap();
        let plan = build_plan(&target(), &version_json(), &inputs(base.clone())).unwrap();
        assert_eq!(plan.java.dlopen_libraries.len(), 10);
        assert_eq!(plan.java.dlopen_all_under, vec![rt.root.to_string_lossy().to_string()]);
        assert_eq!(plan.exec.engine_libraries.len(), 1);
        assert!(plan.exec.engine_libraries[0].ends_with("libopenal.so"));
        fs::remove_dir_all(&base).unwrap();
    }
}

/// Validate a plan document the way the engine will, returning the first reason
/// it would be refused.
///
/// The messages carry the engine's own phrases, because the golden fixtures in
/// `engine/kotlin/src/test/resources/fixtures/plan` match on those phrases: the
/// two languages must reject the same document for the same stated reason.
pub fn validate_plan_json(json: &str) -> Result<(), String> {
    let value: serde_json::Value =
        serde_json::from_str(json).map_err(|error| format!("the plan is not valid JSON: {error}"))?;

    let schema_version = value.get("schema_version").and_then(|v| v.as_u64());
    match schema_version {
        None => return Err("missing field 'schema_version'".to_string()),
        Some(version) if version != SCHEMA_VERSION as u64 => {
            return Err(format!(
                "schema version {version} is not the {SCHEMA_VERSION} this build understands"
            ))
        }
        Some(_) => {}
    }

    if value.get("launch_id").and_then(|v| v.as_str()).map(str::is_empty).unwrap_or(true) {
        return Err("missing field 'launch_id'".to_string());
    }

    let renderer_id = value
        .get("renderer")
        .and_then(|renderer| renderer.get("id"))
        .and_then(|id| id.as_str())
        .unwrap_or("");
    if renderer_id.is_empty() {
        return Err("missing field 'renderer.id'".to_string());
    }

    let args = value
        .get("exec")
        .and_then(|exec| exec.get("args"))
        .and_then(|args| args.as_array());
    match args {
        None => return Err("the plan carries no arguments".to_string()),
        Some(list) if list.is_empty() => return Err("the plan carries no arguments".to_string()),
        Some(_) => {}
    }

    let env = value
        .get("exec")
        .and_then(|exec| exec.get("env"))
        .and_then(|env| env.as_object());
    let bound = value
        .get("exec")
        .and_then(|exec| exec.get("runtime_bound_env"))
        .and_then(|bound| bound.as_array());

    // Some environment entries are process handles rather than values, and only
    // these two exist. A name outside the set is a contract break, and a name that
    // is also a plain env value would have two sources for one value.
    const KNOWN_RUNTIME_BOUND: [&str; 2] = ["DALVIK_JAVAVM", "DALVIK_APPLICATION"];
    let mut seen: Vec<&str> = Vec::new();
    for entry in bound.into_iter().flatten() {
        let Some(name) = entry.as_str() else { continue };
        if !KNOWN_RUNTIME_BOUND.contains(&name) {
            return Err(format!(
                "field 'runtime_bound_env' names '{name}', which is not a runtime handle this build knows"
            ));
        }
        if seen.contains(&name) {
            return Err(format!(
                "field 'runtime_bound_env' lists '{name}' twice: one value, one source"
            ));
        }
        seen.push(name);
        let in_env = env.map(|env| env.contains_key(name)).unwrap_or(false);
        if in_env {
            return Err(format!(
                "field 'runtime_bound_env' names '{name}' while env also sets it: one value, one source"
            ));
        }
    }

    let substituted = value
        .pointer("/account/token_substituted")
        .and_then(|flag| flag.as_bool())
        .unwrap_or(false);
    if !substituted {
        return Err(
            "field 'account.token_substituted' is false: the token was not substituted".to_string(),
        );
    }

    let lwjgl = value
        .pointer("/files/lwjgl_version")
        .and_then(|version| version.as_str())
        .unwrap_or("");
    if lwjgl != "3.3.3" && lwjgl != "3.4.3" {
        return Err(format!(
            "field 'files.lwjgl_version' must be 3.3.3 or 3.4.3, not '{lwjgl}'"
        ));
    }

    let width = value
        .pointer("/derived/render_width")
        .and_then(|width| width.as_u64())
        .unwrap_or(0);
    if width == 0 {
        return Err("field 'render_width' must be at least 1".to_string());
    }
    let height = value
        .pointer("/derived/render_height")
        .and_then(|height| height.as_u64())
        .unwrap_or(0);
    if height == 0 {
        return Err("field 'render_height' must be at least 1".to_string());
    }

    Ok(())
}

#[cfg(test)]
mod fixture_tests {
    use super::*;
    use std::path::PathBuf;

    fn fixtures_dir() -> PathBuf {
        PathBuf::from(env!("CARGO_MANIFEST_DIR"))
            .join("../../../engine/kotlin/src/test/resources/fixtures/plan")
    }

    /// Walk `index.txt` rather than a hard-coded list, so a fixture added later is
    /// picked up with no change here.
    #[test]
    fn the_shared_plan_fixtures_are_accepted_or_refused_as_documented() {
        let dir = fixtures_dir();
        let index = dir.join("index.txt");
        let text = fs::read_to_string(&index)
            .unwrap_or_else(|error| panic!("cannot read {}: {error}", index.display()));

        let mut checked = 0;
        for line in text.lines() {
            let line = line.trim();
            if line.is_empty() || line.starts_with('#') {
                continue;
            }
            let mut columns = line.split('\t');
            let file = columns.next().unwrap_or_default();
            let outcome = columns.next().unwrap_or_default();
            let phrase = columns.next().unwrap_or_default();
            let path = dir.join(file);
            let json = fs::read_to_string(&path)
                .unwrap_or_else(|error| panic!("cannot read {}: {error}", path.display()));

            match outcome {
                "ok" => {
                    if let Err(reason) = validate_plan_json(&json) {
                        panic!("{file} should be accepted, refused with: {reason}");
                    }
                    // The valid fixture must also deserialize into this build's plan.
                    let plan: LaunchPlan = serde_json::from_str(&json)
                        .unwrap_or_else(|error| panic!("{file} does not fit the plan struct: {error}"));
                    assert_eq!(plan.schema_version, SCHEMA_VERSION);
                    assert_eq!(plan.java.dlopen_libraries.len(), 10);
                }
                "reject" => match validate_plan_json(&json) {
                    Ok(()) => panic!("{file} should be refused"),
                    Err(reason) => assert!(
                        reason.contains(phrase),
                        "{file}: refused for the wrong reason\n  expected to contain: {phrase}\n  got: {reason}"
                    ),
                },
                other => panic!("{file}: unknown expected outcome '{other}'"),
            }
            checked += 1;
        }
        assert!(checked >= 10, "only {checked} fixtures were checked");
    }
}

/// The classpath the JVM needs for one version: every library the rules allow,
/// then the client jar. Assembled here so the plan has one source of truth and
/// the caller does not rebuild the library list in Kotlin.
pub fn classpath_for(
    version: &VersionJson,
    game_dir: &str,
    version_dir_name: &str,
    arch: &str,
) -> Vec<String> {
    let ctx = sindbad_manifest::rules::RuleContext::android(arch);
    let mut entries: Vec<String> = sindbad_manifest::resolve_libraries(version, &ctx)
        .into_iter()
        .filter(|library| library.kind == sindbad_manifest::LibraryKind::Jar)
        .filter(|library| {
            // A jar whose coordinates carry a natives classifier is a native
            // archive, not something the JVM classpath should see.
            !library
                .name
                .rsplit(':')
                .next()
                .map(|last| last.starts_with("natives-"))
                .unwrap_or(false)
        })
        .map(|library| format!("{game_dir}/libraries/{}", library.path))
        .collect();
    entries.push(format!(
        "{game_dir}/versions/{version_dir_name}/{version_dir_name}.jar"
    ));
    entries
}

#[cfg(test)]
mod classpath_tests {
    use super::*;

    #[test]
    fn the_classpath_is_the_libraries_then_the_client_jar() {
        let version = VersionJson::parse(
            r#"{"id":"26.4.1","mainClass":"x","libraries":[
                 {"name":"org.lwjgl:lwjgl:3.3.3","downloads":{"artifact":{"path":"org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar","url":"https://example.invalid/a.jar","sha1":"aa","size":1}}},
                 {"name":"org.lwjgl:lwjgl:3.3.3:natives-linux","downloads":{"artifact":{"path":"org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar","url":"https://example.invalid/b.jar","sha1":"bb","size":1}}},
                 {"name":"com.example:windows:1.0","rules":[{"action":"allow","os":{"name":"windows"}}]}
               ]}"#,
        )
        .unwrap();
        let classpath = classpath_for(&version, "/g", "لعبة", "aarch64");
        assert_eq!(classpath.len(), 2, "the windows library and the native jar stay out");
        assert_eq!(classpath[0], "/g/libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar");
        assert_eq!(classpath[1], "/g/versions/لعبة/لعبة.jar");
    }
}

/// One renderer: a readable stable id, the two library names it exposes, and the
/// `graphics_api` values it is valid with.
///
/// `graphics_api` is not the renderer. It is the switch written into options.txt
/// before the game starts, and the two are never interchangeable.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RendererSpec {
    pub id: &'static str,
    /// The name a person reads on a settings screen.
    pub name: &'static str,
    pub gl_library: &'static str,
    pub egl_library: &'static str,
    /// The `graphics_api` values this renderer can present. Forcing Vulkan on a
    /// renderer that cannot present it is a black screen, so the screen offers
    /// only these.
    pub graphics_apis: &'static [&'static str],
    /// The EGL this renderer wraps, which is what `mojoexec` is handed. LTW wraps
    /// the platform's EGL; MobileGlues wraps its own library.
    pub wrapped_egl: &'static str,
    /// The GLES major version the bridge must ask the context for. Declared by the
    /// renderer, never guessed: a renderer that needs ES3 built an ES2 context is a
    /// black screen with a confident log line.
    pub gles_major: u8,
}

/// The renderers whose library names are known. The rest arrive with their names
/// from the engine side rather than being guessed here.
pub const RENDERERS: &[RendererSpec] = &[
    RendererSpec {
        id: "ltw",
        name: "LTW",
        gl_library: "libglxshim.so",
        egl_library: "libltw.so",
        graphics_apis: &["default", "opengl", "default_opengl", "auto"],
        wrapped_egl: "libEGL.so",
        gles_major: 3,
    },
    // MobileGlues is absent on purpose: the APK does not carry libmobileglues.so, and a
    // renderer this list offers is one the launcher promises it can start.
];

pub fn renderer_spec(id: &str) -> Option<&'static RendererSpec> {
    RENDERERS.iter().find(|spec| spec.id == id)
}

/// Refuse a plan whose renderer is unknown, or whose `graphics_api` was given a
/// renderer id. A wrong value here compiles and then fails on a device.
pub fn validate_renderer(renderer_id: &str, graphics_api: &str) -> Result<(), String> {
    if renderer_spec(graphics_api).is_some() {
        return Err(format!(
            "'{graphics_api}' is a renderer id, not a graphics_api value: the two fields are not interchangeable"
        ));
    }
    if !matches!(
        graphics_api,
        "default" | "opengl" | "default_opengl" | "vulkan" | "auto"
    ) {
        return Err(format!(
            "'{graphics_api}' is not a graphics_api value (default, opengl, default_opengl, vulkan, auto)"
        ));
    }
    match renderer_spec(renderer_id) {
        Some(_) => Ok(()),
        None => Err(format!(
            "'{renderer_id}' is not a renderer this build knows"
        )),
    }
}

#[cfg(test)]
mod renderer_tests {
    use super::*;

    #[test]
    fn the_known_renderers_carry_both_library_names() {
        let ltw = renderer_spec("ltw").unwrap();
        assert_eq!(ltw.gl_library, "libglxshim.so");
        assert_eq!(ltw.egl_library, "libltw.so");
        // MobileGlues is withdrawn: the APK does not carry libmobileglues.so, so the list
        // must not offer it, and asking for it must be refused rather than planned.
        assert!(renderer_spec("mobileglues").is_none());
        assert!(validate_renderer("mobileglues", "opengl").is_err());
    }

    #[test]
    fn a_renderer_id_in_the_graphics_api_field_is_refused() {
        let error = validate_renderer("ltw", "ltw").unwrap_err();
        assert!(error.contains("not a graphics_api value"), "{error}");
        assert!(validate_renderer("ltw", "opengl").is_ok());
        assert!(validate_renderer("ltw", "auto").is_ok());
        assert!(validate_renderer("nope", "default").is_err());
    }
}

mod runtime_install_tests {
    use super::*;

    fn temp_root(name: &str) -> PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-plan-runtime-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&path);
        fs::create_dir_all(&path).unwrap();
        path
    }
    #[test]
    fn a_runtime_id_has_to_be_one_plain_folder_name() {
        assert!(is_valid_runtime_id("jre25"));
        assert!(is_valid_runtime_id("jre-17_ea"));
        assert!(!is_valid_runtime_id(""));
        assert!(!is_valid_runtime_id(".."));
        assert!(!is_valid_runtime_id(".hidden"));
        assert!(!is_valid_runtime_id("a/b"));
        assert!(!is_valid_runtime_id("a\\b"));
        assert!(matches!(
            runtime_dir(Path::new("/r"), "../etc"),
            Err(RuntimeInstallError::BadId(_))
        ));
    }

    fn spec(id: &str, major: u32, jdk8: bool) -> RuntimeSpec {
        RuntimeSpec {
            id: id.to_string(),
            java_major: major,
            arch: "aarch64".to_string(),
            jdk8,
            pack_sha256: None,
            source: Some("test".to_string()),
            installed_at: None,
        }
    }

    fn touch_java(dir: &Path, jdk8: bool) {
        let binary = dir.join(java_binary_relative(jdk8));
        fs::create_dir_all(binary.parent().unwrap()).unwrap();
        fs::write(&binary, b"#!/bin/sh\n").unwrap();
    }

    #[test]
    fn an_unsealed_runtime_is_invisible_and_a_sealed_one_is_found() {
        let temp = temp_root("seal");
        let root = temp.join("runtimes");
        let spec = spec("jre25", 25, false);
        let dir = runtime_dir(&root, "jre25").unwrap();
        touch_java(&dir, false);
        assert!(
            discover_runtimes(&root).is_empty(),
            "an unpack without runtime.json is not installed"
        );
        let sealed = seal_runtime(&root, &spec).unwrap();
        assert_eq!(sealed.java_home(), dir);
        assert_eq!(sealed.java_binary(), dir.join("bin").join("java"));
        let found = discover_runtimes(&root);
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].manifest.id, "jre25");
        assert_eq!(found[0].manifest.java_major, 25);
        assert!(!dir.join("runtime.json.tmp").exists(), "the temp file is renamed away");
    }

    fn write_elf(path: &Path, machine: u16) {
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        let mut header = vec![0u8; 20];
        header[0..4].copy_from_slice(b"\x7fELF");
        header[4] = 2;
        header[5] = 1;
        header[18..20].copy_from_slice(&machine.to_le_bytes());
        fs::write(path, header).unwrap();
    }

    #[test]
    fn a_foreign_library_the_launch_needs_is_not_sealed() {
        let temp = temp_root("mixed");
        let root = temp.join("runtimes");
        let mut spec = spec("jre25", 25, false);
        spec.arch = "x86_64".to_string();
        let dir = runtime_dir(&root, "jre25").unwrap();
        touch_java(&dir, false);
        // libjli is the first library a launch loads, so a foreign one is fatal.
        write_elf(&dir.join("lib").join("libjli.so"), 183);
        write_elf(&dir.join("lib").join("libawt_xawt.so"), 183);
        let error = seal_runtime(&root, &spec).unwrap_err();
        let message = format!("{error:?}");
        assert!(message.contains("lib/libjli.so"), "names the file: {message}");
        assert!(message.contains("AArch64"), "names what the file is: {message}");
        assert!(message.contains("x86-64"), "names what the device is: {message}");
        assert!(!dir.join("runtime.json").exists(), "a refused runtime is not sealed");
    }

    #[test]
    fn a_foreign_library_the_launch_never_loads_is_recorded_as_a_warning() {
        let temp = temp_root("warning");
        let root = temp.join("runtimes");
        let mut spec = spec("jre25", 25, false);
        spec.arch = "x86_64".to_string();
        let dir = runtime_dir(&root, "jre25").unwrap();
        touch_java(&dir, false);
        write_elf(&dir.join("lib").join("libjli.so"), 62);
        // libawt_xawt is a renderer-side library a Minecraft launch never opens.
        write_elf(&dir.join("lib").join("libawt_xawt.so"), 183);

        let sealed = seal_runtime(&root, &spec).unwrap();
        assert_eq!(sealed.java_home(), dir);
        assert_eq!(sealed.manifest.warnings.len(), 1, "{:?}", sealed.manifest.warnings);
        let warning = &sealed.manifest.warnings[0];
        assert!(warning.contains("lib/libawt_xawt.so"), "{warning}");
        assert!(warning.contains("AArch64"), "{warning}");
        assert!(warning.contains("x86-64"), "{warning}");

        // The warning has to survive the manifest, or the screen can never show it.
        let found = discover_runtimes(&root);
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].manifest.warnings, sealed.manifest.warnings);
    }

    #[test]
    fn a_jdk8_runtime_resolves_java_home_into_jre() {
        let temp = temp_root("jdk8");
        let root = temp.join("runtimes");
        let spec = spec("jre8", 8, true);
        let dir = runtime_dir(&root, "jre8").unwrap();
        touch_java(&dir, true);
        let sealed = seal_runtime(&root, &spec).unwrap();
        assert_eq!(sealed.java_home(), dir.join("jre"));
        assert_eq!(sealed.java_binary(), dir.join("jre").join("bin").join("java"));
    }

    #[test]
    fn a_runtime_without_a_java_binary_is_not_sealed() {
        let temp = temp_root("nojava");
        let root = temp.join("runtimes");
        let spec = spec("jre21", 21, false);
        let dir = runtime_dir(&root, "jre21").unwrap();
        fs::create_dir_all(dir.join("lib")).unwrap();
        let error = seal_runtime(&root, &spec).unwrap_err();
        assert!(
            matches!(error, RuntimeInstallError::Incomplete(_)),
            "{error}"
        );
        assert!(!dir.join(RUNTIME_MANIFEST).exists());
        assert!(discover_runtimes(&root).is_empty());
    }

    #[test]
    fn sealing_twice_keeps_the_runtime_installed() {
        let temp = temp_root("clobber");
        let root = temp.join("runtimes");
        let spec = spec("jre17", 17, false);
        let dir = runtime_dir(&root, "jre17").unwrap();
        touch_java(&dir, false);
        let sealed = seal_runtime(&root, &spec).unwrap();
        assert_eq!(sealed.manifest.id, "jre17");
        let stamped = sealed.manifest.installed_at.clone();
        assert!(stamped.is_some(), "Rust stamps the install time");
        let again = seal_runtime(&root, &spec).unwrap();
        assert_eq!(again.manifest.id, "jre17", "sealing twice is not an error");
    }

    #[test]
    fn a_staging_directory_is_not_a_runtime() {
        let temp = temp_root("stale");
        let root = temp.join("runtimes");
        let spec = spec("jre25", 25, false);
        let staging = root.join("jre25.partial");
        touch_java(&staging, false);
        assert!(discover_runtimes(&root).is_empty(), "staging is never discovered");
        assert!(matches!(
            seal_runtime(&root, &spec),
            Err(RuntimeInstallError::Incomplete(_))
        ));
    }
}
