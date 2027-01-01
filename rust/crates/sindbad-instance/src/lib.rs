//! Instances: one folder per game, its configuration, and the directory layout
//! everything else writes into.

use serde::{Deserialize, Serialize};
use std::fs;
use std::io;
use std::path::{Component, Path, PathBuf};

pub const CONFIG_FILE: &str = "instance.json";
pub const GAME_DIR: &str = "minecraft";

/// Where every file of one instance lives. Kept as a plain path so the same code
/// runs on the host in tests and on the phone.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct InstanceLayout {
    root: PathBuf,
}

impl InstanceLayout {
    pub fn new(root: impl Into<PathBuf>) -> Self {
        Self { root: root.into() }
    }

    pub fn root(&self) -> &Path {
        &self.root
    }

    pub fn config_path(&self) -> PathBuf {
        self.root.join(CONFIG_FILE)
    }

    pub fn game_dir(&self) -> PathBuf {
        self.root.join(GAME_DIR)
    }

    pub fn versions_dir(&self) -> PathBuf {
        self.game_dir().join("versions")
    }

    pub fn libraries_dir(&self) -> PathBuf {
        self.game_dir().join("libraries")
    }

    pub fn assets_dir(&self) -> PathBuf {
        self.game_dir().join("assets")
    }

    pub fn assets_indexes_dir(&self) -> PathBuf {
        self.assets_dir().join("indexes")
    }

    pub fn assets_objects_dir(&self) -> PathBuf {
        self.assets_dir().join("objects")
    }

    pub fn mods_dir(&self) -> PathBuf {
        self.game_dir().join("mods")
    }

    pub fn saves_dir(&self) -> PathBuf {
        self.game_dir().join("saves")
    }

    pub fn logs_dir(&self) -> PathBuf {
        self.root.join("logs")
    }

    /// Native libraries are unpacked per version, so switching version cannot
    /// leave a stale `.so` behind.
    pub fn natives_dir(&self, version_id: &str) -> PathBuf {
        self.game_dir().join("natives").join(version_id)
    }

    pub fn version_dir(&self, version_id: &str) -> PathBuf {
        self.versions_dir().join(version_id)
    }

    pub fn ensure(&self) -> io::Result<()> {
        for dir in [
            self.root.clone(),
            self.game_dir(),
            self.versions_dir(),
            self.libraries_dir(),
            self.assets_indexes_dir(),
            self.assets_objects_dir(),
            self.mods_dir(),
            self.saves_dir(),
            self.logs_dir(),
        ] {
            fs::create_dir_all(dir)?;
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InstanceConfig {
    pub id: String,
    pub name: String,
    pub version_id: String,
    pub ram_mb: u32,
    #[serde(default)]
    pub created_at: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_played_at: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub renderer: Option<String>,
    /// 1.0 is the panel's native resolution. The weak-device profile starts at
    /// 0.8 so a 3 GB phone renders fewer pixels than its screen has.
    #[serde(default = "default_resolution_scale")]
    pub resolution_scale: f32,
}

fn default_resolution_scale() -> f32 {
    1.0
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum InstanceError {
    EmptyName,
    Io(String),
    Json(String),
}

impl std::fmt::Display for InstanceError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            InstanceError::EmptyName => write!(f, "the instance needs a name"),
            InstanceError::Io(message) => write!(f, "io error: {message}"),
            InstanceError::Json(message) => write!(f, "invalid instance config: {message}"),
        }
    }
}

impl std::error::Error for InstanceError {}

impl From<io::Error> for InstanceError {
    fn from(error: io::Error) -> Self {
        InstanceError::Io(error.to_string())
    }
}

impl From<serde_json::Error> for InstanceError {
    fn from(error: serde_json::Error) -> Self {
        InstanceError::Json(error.to_string())
    }
}

impl InstanceConfig {
    pub fn create(
        name: &str,
        version_id: &str,
        total_ram_mb: u64,
        created_at: &str,
    ) -> Result<Self, InstanceError> {
        let name = name.trim();
        if name.is_empty() {
            return Err(InstanceError::EmptyName);
        }
        Ok(Self {
            id: slug(name),
            name: name.to_string(),
            version_id: version_id.to_string(),
            ram_mb: ram_for_device(total_ram_mb),
            created_at: created_at.to_string(),
            last_played_at: None,
            renderer: None,
            resolution_scale: if total_ram_mb <= 3072 { 0.8 } else { 1.0 },
        })
    }

    pub fn save(&self, layout: &InstanceLayout) -> Result<(), InstanceError> {
        layout.ensure()?;
        let json = serde_json::to_string_pretty(self)?;
        fs::write(layout.config_path(), json)?;
        Ok(())
    }

    pub fn load(layout: &InstanceLayout) -> Result<Self, InstanceError> {
        let json = fs::read_to_string(layout.config_path())?;
        Ok(serde_json::from_str(&json)?)
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InstanceSummary {
    pub id: String,
    pub name: String,
    pub version_id: String,
    pub ram_mb: u32,
    pub size_bytes: u64,
}

/// A folder name that is safe on every file system and still reads like the name
/// the user typed. Arabic letters are kept as they are.
pub fn slug(name: &str) -> String {
    let mut out = String::with_capacity(name.len());
    let mut last_was_dash = false;
    for character in name.trim().chars() {
        let keep = character.is_alphanumeric() || character == '_' || character == '-';
        if keep {
            for lower in character.to_lowercase() {
                out.push(lower);
            }
            last_was_dash = false;
        } else if !last_was_dash && !out.is_empty() {
            out.push('-');
            last_was_dash = true;
        }
        if out.chars().count() >= 48 {
            break;
        }
    }
    let trimmed = out.trim_matches('-').to_string();
    if trimmed.is_empty() {
        "instance".to_string()
    } else {
        trimmed
    }
}

/// How much heap a device gets. The buckets are deliberately conservative: on a
/// 3 GB phone the game needs room for the system and for the renderer too.
pub fn ram_for_device(total_ram_mb: u64) -> u32 {
    match total_ram_mb {
        0..=2048 => 768,
        2049..=3072 => 1024,
        3073..=4096 => 1536,
        4097..=6144 => 2048,
        _ => 3072,
    }
}

/// True when `path` cannot escape the directory it is resolved against.
pub fn is_safe_relative(path: &Path) -> bool {
    if path.is_absolute() {
        return false;
    }
    let mut components = path.components();
    let Some(first) = components.next() else {
        return false;
    };
    if !matches!(first, Component::Normal(_)) {
        return false;
    }
    path.components().all(|component| matches!(component, Component::Normal(_)))
}

pub fn dir_size(path: &Path) -> u64 {
    let mut total = 0;
    let Ok(entries) = fs::read_dir(path) else {
        return 0;
    };
    for entry in entries.flatten() {
        let Ok(metadata) = entry.metadata() else {
            continue;
        };
        if metadata.is_dir() {
            total += dir_size(&entry.path());
        } else {
            total += metadata.len();
        }
    }
    total
}

pub fn list_instances(root: &Path) -> io::Result<Vec<InstanceSummary>> {
    let mut found = Vec::new();
    if !root.is_dir() {
        return Ok(found);
    }
    for entry in fs::read_dir(root)?.flatten() {
        if !entry.path().is_dir() {
            continue;
        }
        let layout = InstanceLayout::new(entry.path());
        let Ok(config) = InstanceConfig::load(&layout) else {
            continue;
        };
        found.push(InstanceSummary {
            id: config.id,
            name: config.name,
            version_id: config.version_id,
            ram_mb: config.ram_mb,
            size_bytes: dir_size(&layout.game_dir()),
        });
    }
    found.sort_by(|a, b| a.name.cmp(&b.name));
    Ok(found)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_root(name: &str) -> PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-instance-test-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&path);
        path
    }

    #[test]
    fn the_layout_puts_everything_below_the_instance_root() {
        let layout = InstanceLayout::new("/data/instances/main");
        assert_eq!(layout.config_path(), Path::new("/data/instances/main/instance.json"));
        assert_eq!(layout.game_dir(), Path::new("/data/instances/main/minecraft"));
        assert_eq!(
            layout.libraries_dir(),
            Path::new("/data/instances/main/minecraft/libraries")
        );
        assert_eq!(
            layout.natives_dir("26.4.1"),
            Path::new("/data/instances/main/minecraft/natives/26.4.1")
        );
    }

    #[test]
    fn ensure_creates_the_tree_once() {
        let root = temp_root("ensure");
        let layout = InstanceLayout::new(&root);
        layout.ensure().unwrap();
        layout.ensure().unwrap();
        assert!(layout.assets_objects_dir().is_dir());
        assert!(layout.logs_dir().is_dir());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_config_round_trips_through_disk() {
        let root = temp_root("config");
        let layout = InstanceLayout::new(&root);
        let config = InstanceConfig::create("سندباد لانشر", "26.4.1", 3000, "2027-01-01T17:00:00Z")
            .unwrap();
        config.save(&layout).unwrap();
        let loaded = InstanceConfig::load(&layout).unwrap();
        assert_eq!(loaded, config);
        assert_eq!(loaded.id, "سندباد-لانشر");
        assert_eq!(loaded.ram_mb, 1024);
        assert!((loaded.resolution_scale - 0.8).abs() < f32::EPSILON);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn names_become_safe_folder_names() {
        assert_eq!(slug("My Instance!!"), "my-instance");
        assert_eq!(slug("  spaced   out  "), "spaced-out");
        assert_eq!(slug("../../etc/passwd"), "etc-passwd");
        assert_eq!(slug("---"), "instance");
        assert_eq!(slug("سندباد"), "سندباد");
        assert_eq!(slug("1.21.1"), "1-21-1");
        assert!(slug(&"a".repeat(200)).len() <= 48);
    }

    #[test]
    fn an_empty_name_is_refused() {
        assert_eq!(
            InstanceConfig::create("   ", "26.4.1", 3000, "").unwrap_err(),
            InstanceError::EmptyName
        );
    }

    #[test]
    fn ram_buckets_are_conservative_on_small_phones() {
        assert_eq!(ram_for_device(2048), 768);
        assert_eq!(ram_for_device(3000), 1024);
        assert_eq!(ram_for_device(3072), 1024);
        assert_eq!(ram_for_device(4096), 1536);
        assert_eq!(ram_for_device(6144), 2048);
        assert_eq!(ram_for_device(8192), 3072);
    }

    #[test]
    fn relative_paths_cannot_escape() {
        assert!(is_safe_relative(Path::new("minecraft/mods/a.jar")));
        assert!(!is_safe_relative(Path::new("../outside")));
        assert!(!is_safe_relative(Path::new("/etc/passwd")));
        assert!(!is_safe_relative(Path::new("")));
        assert!(!is_safe_relative(Path::new("minecraft/../../outside")));
    }

    #[test]
    fn listing_finds_only_real_instances() {
        let root = temp_root("list");
        fs::create_dir_all(&root).unwrap();
        let one = InstanceLayout::new(root.join("one"));
        InstanceConfig::create("One", "26.4.1", 3000, "")
            .unwrap()
            .save(&one)
            .unwrap();
        fs::write(one.game_dir().join("x.bin"), b"12345").unwrap();
        fs::create_dir_all(root.join("not-an-instance")).unwrap();

        let found = list_instances(&root).unwrap();
        assert_eq!(found.len(), 1);
        assert_eq!(found[0].name, "One");
        assert_eq!(found[0].size_bytes, 5);
        fs::remove_dir_all(&root).unwrap();
    }
}
