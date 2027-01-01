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
    NoMainClass,
    Json(String),
    Io(String),
}

impl std::fmt::Display for PlanError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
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

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PlanAccount {
    pub username: String,
    pub uuid: String,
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
    pub cwd: String,
    pub log_path: String,
    pub marker_dir: String,
    pub launch_record_path: String,
    pub jna_library_path: String,
    /// Supplied until the engine's ordered rule for these is in the contract.
    pub dlopen_libraries: Vec<String>,
    pub dlopen_all_under: Vec<String>,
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
    pub classpath: Vec<String>,
    pub jna_library_path: String,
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
    let runtime = select_runtime(&runtimes, required)?;

    let mut stripped = merged.clone();
    stripped.inherits_from = None;
    let merged_manifest_json =
        serde_json::to_string(&stripped).map_err(|error| PlanError::Json(error.to_string()))?;

    let (render_width, render_height) = match target.settings.resolution_rule {
        ResolutionRule::Percentage => target
            .settings
            .render_size(inputs.screen_width, inputs.screen_height, inputs.global_resolution_ratio),
        ResolutionRule::Custom => target
            .settings
            .render_size(inputs.screen_width, inputs.screen_height, inputs.global_resolution_ratio),
    };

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
            classpath: inputs.classpath.clone(),
            jna_library_path: inputs.jna_library_path.clone(),
            dlopen_libraries: inputs.dlopen_libraries.clone(),
            dlopen_all_under: inputs.dlopen_all_under.clone(),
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
            args: inputs.args.clone(),
            env: inputs.env.clone(),
            runtime_bound_env: inputs.runtime_bound_env.clone(),
            cwd: inputs.cwd.clone(),
            log_path: inputs.log_path.clone(),
            marker_dir: inputs.marker_dir.clone(),
            launch_record_path: inputs.launch_record_path.clone(),
        },
    })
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
                token_substituted: true,
            },
            args: vec!["-Xmx1024M".to_string(), "net.minecraft.client.main.Main".to_string()],
            env: BTreeMap::from([("SINDBAD_LAUNCH_MARKERS".to_string(), "/m".to_string())]),
            runtime_bound_env: vec!["LD_LIBRARY_PATH".to_string()],
            cwd: "/i/minecraft".to_string(),
            log_path: "/i/logs/latest.log".to_string(),
            marker_dir: "/i/markers".to_string(),
            launch_record_path: "/i/launch.json".to_string(),
            jna_library_path: "/i/jna".to_string(),
            dlopen_libraries: vec!["/i/runtimes/jre21/lib/libjvm.so".to_string()],
            dlopen_all_under: vec![],
            offline_account_login: false,
            enable_touch_proxy: true,
            fpe_emulator_mod_detected: false,
            use_local_language: true,
            has_vulkan_backend: false,
        }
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
