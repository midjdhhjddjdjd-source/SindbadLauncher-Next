//! Instances: one folder per game, its configuration, and the directory layout
//! everything else writes into.

use serde::{Deserialize, Serialize};
use std::fs;
use std::io;
use std::path::{Component, Path, PathBuf};

/// The launcher-wide settings file, beside the instance folders.
pub const GLOBAL_FILE: &str = "global.json";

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
    /// Folder name under `versions_home`. A slug, never display text, and it
    /// moves with a rename.
    #[serde(default)]
    pub version_dir_name: String,
    /// Where the game directory is when isolation is off and no custom path is set.
    #[serde(default)]
    pub game_home: Option<String>,
    #[serde(default)]
    pub custom_game_path: Option<String>,
    #[serde(default)]
    pub settings: LaunchSettings,
    #[serde(default)]
    pub quick_play: Option<QuickPlay>,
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
    /// The offline player name. None means nobody has typed one yet, and the
    /// planner uses its own default rather than this crate inventing a name.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub player_name: Option<String>,
}

fn default_resolution_scale() -> f32 {
    1.0
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum InstanceError {
    EmptyName,
    NameTaken,
    Io(String),
    Json(String),
}

impl std::fmt::Display for InstanceError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            InstanceError::EmptyName => write!(f, "the instance needs a name"),
            InstanceError::NameTaken => write!(f, "an instance with that name already exists"),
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
        let slug_name = slug(name);
        Ok(Self {
            id: slug_name.clone(),
            name: name.to_string(),
            version_id: version_id.to_string(),
            version_dir_name: slug_name,
            game_home: None,
            custom_game_path: None,
            settings: LaunchSettings::for_device(total_ram_mb),
            quick_play: None,
            created_at: created_at.to_string(),
            last_played_at: None,
            renderer: None,
            resolution_scale: if total_ram_mb <= 3072 { 0.8 } else { 1.0 },
            player_name: None,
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

/// Whether an id is one plain folder name under the instances root. The same
/// rule the runtime ids use, for the same reason: an id that is a path could
/// point outside the root, and delete would then remove the wrong thing.
pub fn is_valid_instance_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 128
        && !id.starts_with('.')
        && !id.contains('/')
        && !id.contains('\\')
        && id != ".."
}

/// Records that this instance was launched now, which is what orders the list.
pub fn mark_played(root: &Path, id: &str, now: &str) -> Result<InstanceConfig, InstanceError> {
    if !is_valid_instance_id(id) {
        return Err(InstanceError::Io(format!(
            "'{id}' is not an instance id: it has to be one plain folder name"
        )));
    }
    let layout = InstanceLayout::new(root.join(id));
    let mut config = InstanceConfig::load(&layout)?;
    config.last_played_at = Some(now.to_string());
    config.save(&layout)?;
    Ok(config)
}

/// Deletes an instance and everything under it.
///
/// The name is checked before anything is removed, and the path is checked to be
/// inside the root afterwards, because this is the one call in the crate that
/// destroys work.
pub fn delete_instance(root: &Path, id: &str) -> Result<(), InstanceError> {
    if !is_valid_instance_id(id) {
        return Err(InstanceError::Io(format!(
            "'{id}' is not an instance id: it has to be one plain folder name"
        )));
    }
    let dir = root.join(id);
    let canonical_root = root.canonicalize().unwrap_or_else(|_| root.to_path_buf());
    let canonical_dir = dir.canonicalize().map_err(|error| {
        InstanceError::Io(format!("{}: {error}", dir.display()))
    })?;
    if !canonical_dir.starts_with(&canonical_root) || canonical_dir == canonical_root {
        return Err(InstanceError::Io(format!(
            "refusing to delete {}: it is not inside the instances root",
            dir.display()
        )));
    }
    fs::remove_dir_all(&canonical_dir)?;
    Ok(())
}

/// Renames an instance: the display name, the folder, and the version folder with
/// its json and jar, so the launch face keeps pointing at files that exist.
pub fn rename_instance(
    root: &Path,
    id: &str,
    new_name: &str,
) -> Result<InstanceConfig, InstanceError> {
    let new_name = new_name.trim();
    if new_name.is_empty() {
        return Err(InstanceError::EmptyName);
    }
    if !is_valid_instance_id(id) {
        return Err(InstanceError::Io(format!(
            "'{id}' is not an instance id: it has to be one plain folder name"
        )));
    }
    let old_dir = root.join(id);
    let layout = InstanceLayout::new(old_dir.clone());
    let mut config = InstanceConfig::load(&layout)?;

    let new_id = slug(new_name);
    if new_id.is_empty() {
        return Err(InstanceError::EmptyName);
    }
    let new_dir = root.join(&new_id);
    let renaming_folder = new_id != config.id;
    if renaming_folder && new_dir.exists() {
        return Err(InstanceError::NameTaken);
    }

    // The version folder is named by the instance, so it moves with it: a folder
    // left behind would leave the client jar where the plan no longer looks.
    let old_version_dir_name = config.version_dir_name.clone();

    if renaming_folder {
        fs::rename(&old_dir, &new_dir)?;
    }
    // Read from the layout the instance lives in now: after the move the old
    // path is gone, and looking there would skip the version files entirely.
    let new_layout = InstanceLayout::new(new_dir.clone());
    let old_version_dir = new_layout.versions_dir().join(&old_version_dir_name);
    let new_version_dir = new_layout.versions_dir().join(&new_id);

    if renaming_folder && old_version_dir.is_dir() && old_version_dir_name != new_id {
        fs::rename(&old_version_dir, &new_version_dir)?;
        let old_json = new_version_dir.join(format!("{old_version_dir_name}.json"));
        if old_json.is_file() {
            fs::rename(&old_json, new_version_dir.join(format!("{new_id}.json")))?;
        }
        let old_jar = new_version_dir.join(format!("{old_version_dir_name}.jar"));
        if old_jar.is_file() {
            fs::rename(&old_jar, new_version_dir.join(format!("{new_id}.jar")))?;
        }
    }

    config.name = new_name.to_string();
    config.id = new_id.clone();
    config.version_dir_name = new_id;
    config.save(&new_layout)?;
    Ok(config)
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct InstanceSummary {
    pub id: String,
    pub name: String,
    pub version_id: String,
    pub ram_mb: u32,
    pub size_bytes: u64,
    /// When this instance was last launched, if it ever was. A list sorts on it
    /// so the install a person used last is the one in front of them.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub last_played_at: Option<String>,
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
            ram_mb: config.settings.ram_mb,
            size_bytes: dir_size(&layout.game_dir()),
            last_played_at: config.last_played_at.clone(),
        });
    }
    // Most recent first, and anything never played after anything that was. The
    // name breaks a tie so the order does not shuffle between two runs.
    found.sort_by(|a, b| match (&a.last_played_at, &b.last_played_at) {
        // Newest timestamp first: compare the other way round on purpose.
        (Some(one), Some(other)) => other.cmp(one).then_with(|| a.name.cmp(&b.name)),
        (Some(_), None) => std::cmp::Ordering::Less,
        (None, Some(_)) => std::cmp::Ordering::Greater,
        (None, None) => a.name.cmp(&b.name),
    });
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
        assert_eq!(loaded.settings.ram_mb, 1024);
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

// ---------------------------------------------------------------------------
// Launch face of an instance
// ---------------------------------------------------------------------------

/// The folder the launcher owns inside a version directory: log, icon, version
/// config and the renderer config folder.
pub const LAUNCHER_IDENTIFIER: &str = "sindbad";

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum VersionType {
    Release,
    Snapshot,
    Old,
    Unknown,
}

impl VersionType {
    /// The word the engine and the plan use for this kind.
    pub fn label(&self) -> &'static str {
        match self {
            Self::Release => "release",
            Self::Snapshot => "snapshot",
            Self::Old => "old",
            Self::Unknown => "unknown",
        }
    }

    /// Mojang writes `release`, `snapshot`, `old_beta` and `old_alpha`; the
    /// engine only needs to know old from current.
    pub fn from_manifest_kind(kind: &str) -> Self {
        match kind {
            "release" => Self::Release,
            "snapshot" => Self::Snapshot,
            "old_beta" | "old_alpha" => Self::Old,
            _ => Self::Unknown,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GraphicsApi {
    /// The game's own setting wins.
    Default,
    /// Force OpenGL in options.txt.
    Opengl,
    /// Set OpenGL only when the game had set nothing.
    DefaultOpengl,
    /// Force Vulkan.
    Vulkan,
    /// Leave options.txt alone.
    Auto,
}

impl GraphicsApi {
    /// The literal this setting writes into options.txt, without its quotes, or
    /// None when the setting never writes anything.
    ///
    /// `default_opengl` writes the same `opengl` literal as `opengl`: the two
    /// differ only in when they write, not in what they write. There is no
    /// `default_opengl` value in the file, and the game does not read one.
    pub fn written_value(&self) -> Option<&'static str> {
        match self {
            Self::Default => Some("default"),
            Self::Opengl => Some("opengl"),
            Self::DefaultOpengl => Some("opengl"),
            Self::Vulkan => Some("vulkan"),
            Self::Auto => None,
        }
    }

    /// Whether this setting replaces a value the file already holds. `default`
    /// and `default_opengl` only fill an absent key, which is the whole
    /// difference between them and their always-writing counterparts.
    pub fn overwrites_existing(&self) -> bool {
        matches!(self, Self::Opengl | Self::Vulkan)
    }
}

/// The options.txt key the game reads the graphics backend from.
pub const GRAPHICS_BACKEND_KEY: &str = "preferredGraphicsBackend";

/// The client jar entry that has to exist for the key to mean anything. When it
/// is missing the game ignores the setting, so the file is left alone.
pub const GRAPHICS_BACKEND_JAR_ENTRY: &str = "net/minecraft/client/PreferredGraphicsApi.class";

/// The current value of the key in an options.txt, unquoted, or None when the
/// file has no such key.
///
/// The caller needs this before deciding, because `default` and
/// `default_opengl` only write when the key is absent.
pub fn read_graphics_backend(options_txt: &str) -> Option<String> {
    let prefix = format!("{GRAPHICS_BACKEND_KEY}:");
    options_txt.lines().find_map(|line| {
        let value = line.trim().strip_prefix(&prefix)?;
        Some(value.trim().trim_matches('"').to_string())
    })
}

/// The exact `preferredGraphicsBackend` line to write into an instance's
/// options.txt, or None when the file must be left untouched.
///
/// `client_declares_key` is whether the version's client jar contains
/// [GRAPHICS_BACKEND_JAR_ENTRY]; `current_value` is what
/// [read_graphics_backend] returned for the same file. The value goes in quoted
/// because options.txt stores this option as a string.
pub fn graphics_backend_line(
    setting: GraphicsApi,
    client_declares_key: bool,
    current_value: Option<&str>,
) -> Option<String> {
    if !client_declares_key {
        return None;
    }
    let value = setting.written_value()?;
    if current_value.is_some() && !setting.overwrites_existing() {
        return None;
    }
    Some(format!("{GRAPHICS_BACKEND_KEY}:\"{value}\""))
}

/// What applying the graphics setting did, so a screen can say it out loud
/// instead of implying the file changed when it did not.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum GraphicsOutcome {
    /// The line was written, and this is it.
    Written(String),
    /// The client jar does not carry the key, so the game would ignore it and
    /// the file is left alone.
    JarDoesNotDeclareKey,
    /// The setting never writes anything (`auto`).
    NothingToWrite,
    /// The file already held a value and this setting only fills an absent one.
    KeptExisting(String),
}

impl GraphicsOutcome {
    pub fn label(&self) -> &'static str {
        match self {
            Self::Written(_) => "written",
            Self::JarDoesNotDeclareKey => "jar_does_not_declare_key",
            Self::NothingToWrite => "nothing_to_write",
            Self::KeptExisting(_) => "kept_existing",
        }
    }

    /// The value the file holds after the call, when there is one.
    pub fn value(&self) -> Option<&str> {
        match self {
            Self::Written(line) => line
                .split_once(':')
                .map(|(_, value)| value.trim().trim_matches('"')),
            Self::KeptExisting(value) => Some(value.as_str()),
            _ => None,
        }
    }
}

/// Applies the graphics backend setting to an instance's options.txt.
///
/// The file is the game's, so it is edited in place and only that one line is
/// touched: every other option the player set stays exactly as it was. When the
/// jar does not declare the key, nothing is written, because the game would
/// ignore the setting and the file would carry a lie.
pub fn apply_graphics_backend(
    layout: &InstanceLayout,
    setting: GraphicsApi,
    client_declares_key: bool,
) -> std::io::Result<GraphicsOutcome> {
    let path = layout.game_dir().join("options.txt");
    let existing = fs::read_to_string(&path).unwrap_or_default();
    let current = read_graphics_backend(&existing);
    let wanted = setting.written_value();
    let Some(line) = graphics_backend_line(setting, client_declares_key, current.as_deref()) else {
        return Ok(match (client_declares_key, wanted, current) {
            (false, _, _) => GraphicsOutcome::JarDoesNotDeclareKey,
            (true, None, _) => GraphicsOutcome::NothingToWrite,
            (true, Some(_), Some(value)) => GraphicsOutcome::KeptExisting(value),
            (true, Some(_), None) => GraphicsOutcome::NothingToWrite,
        });
    };

    let prefix = format!("{GRAPHICS_BACKEND_KEY}:");
    let mut lines: Vec<String> = existing.lines().map(str::to_string).collect();
    match lines.iter().position(|l| l.trim_start().starts_with(&prefix)) {
        Some(index) => lines[index] = line.clone(),
        None => lines.push(line.clone()),
    }
    let mut text = lines.join("\n");
    if !text.ends_with('\n') {
        text.push('\n');
    }
    fs::create_dir_all(layout.game_dir())?;
    fs::write(path, text)?;
    Ok(GraphicsOutcome::Written(line))
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum QuickPlayMode {
    Singleplayer,
    Server,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct QuickPlay {
    pub mode: QuickPlayMode,
    pub target: String,
}

/// The render scale is a percentage, not a fraction, and it may upscale.
pub const MIN_RESOLUTION_RATIO: u32 = 25;
pub const MAX_RESOLUTION_RATIO: u32 = 300;
/// Written once when the key is absent. Nothing recomputes it later.
pub const DEFAULT_RESOLUTION_RATIO: u32 = 80;
/// The stored value that means "unset, follow the global setting". It must never
/// reach the plan: `effective_resolution_ratio` resolves it first.
pub const UNSET_RESOLUTION_RATIO: u32 = 0;
/// The low-end boundary, from the old launcher: total RAM at or below this is a
/// weak device. It appears once more in the old code as a per-launch graphics
/// policy; that is a different thing and is not implemented here.
pub const LOW_END_RAM_MB: u64 = 3584;

/// What a brand-new instance starts at. Written once, never recomputed.
pub fn first_run_resolution_ratio(total_ram_mb: u64) -> u32 {
    if total_ram_mb <= LOW_END_RAM_MB {
        DEFAULT_RESOLUTION_RATIO
    } else {
        100
    }
}

/// The weak-device profile is two settings, not one: a lower render scale and
/// sustained performance. Written together, once.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct FirstRunProfile {
    pub resolution_ratio: u32,
    pub sustained_performance: bool,
}

pub fn first_run_profile(total_ram_mb: u64) -> FirstRunProfile {
    let low_end = total_ram_mb <= LOW_END_RAM_MB;
    FirstRunProfile {
        resolution_ratio: if low_end { DEFAULT_RESOLUTION_RATIO } else { 100 },
        sustained_performance: low_end,
    }
}

/// Launcher-wide settings, as far as the first run is concerned.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case", default)]
pub struct GlobalDefaults {
    pub resolution_ratio: Option<u32>,
    pub sustained_performance: Option<bool>,
    pub first_run_profile_applied: bool,
}

impl Default for GlobalDefaults {
    fn default() -> Self {
        Self {
            resolution_ratio: None,
            sustained_performance: None,
            first_run_profile_applied: false,
        }
    }
}

impl GlobalDefaults {
    /// Write the weak-device profile exactly once, and only into keys that were
    /// never written. Returns true when it wrote anything, so the caller can log
    /// the decision instead of guessing whether it ran.
    pub fn apply_first_run_profile(&mut self, total_ram_mb: u64) -> bool {
        if self.first_run_profile_applied {
            return false;
        }
        let profile = first_run_profile(total_ram_mb);
        let mut wrote = false;
        if self.resolution_ratio.is_none() {
            self.resolution_ratio = Some(profile.resolution_ratio);
            wrote = true;
        }
        if self.sustained_performance.is_none() {
            self.sustained_performance = Some(profile.sustained_performance);
            wrote = true;
        }
        self.first_run_profile_applied = true;
        wrote
    }

    pub fn resolution_ratio_or_default(&self) -> u32 {
        self.resolution_ratio.unwrap_or(100)
    }

    /// The launcher-wide settings file, beside the instances rather than inside any of
    /// them. One file for the whole launcher, which is what "global" means.
    pub fn path(instances_root: &Path) -> PathBuf {
        instances_root.join(GLOBAL_FILE)
    }

    /// Reads the file, or the defaults when there is none. A file that does not parse is
    /// treated as absent rather than fatal: losing the launcher's defaults is not worth
    /// refusing to start, and the first-run profile will write them again.
    pub fn load(instances_root: &Path) -> Self {
        fs::read_to_string(Self::path(instances_root))
            .ok()
            .and_then(|json| serde_json::from_str(&json).ok())
            .unwrap_or_default()
    }

    pub fn save(&self, instances_root: &Path) -> Result<(), InstanceError> {
        let path = Self::path(instances_root);
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)?;
        }
        fs::write(&path, serde_json::to_string_pretty(self)?)?;
        Ok(())
    }

    /// What a launch reads: the stored defaults, with the weak-device profile applied
    /// once if nothing has ever chosen a value. A value the person chose is never
    /// overwritten, and the file is written only when the profile actually wrote.
    pub fn load_or_initialise(instances_root: &Path, total_ram_mb: u64) -> Self {
        let mut defaults = Self::load(instances_root);
        if defaults.apply_first_run_profile(total_ram_mb) {
            let _ = defaults.save(instances_root);
        }
        defaults
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ResolutionRule {
    Percentage,
    Custom,
}

/// What the user chose for this instance. Nothing here is a fact the last launch
/// observed: those are recomputed per launch and belong to the plan.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct LaunchSettings {
    pub renderer: String,
    pub driver: String,
    pub graphics_api: GraphicsApi,
    pub java_runtime: String,
    pub jvm_args: String,
    pub game_args: String,
    /// Clamped on read, never below 256.
    pub ram_mb: u32,
    /// Percent, 25..=300, and 0 means "unset, follow the global setting".
    pub resolution_ratio: u32,
    pub resolution_rule: ResolutionRule,
    /// Used when the rule is `Custom`; letterboxed to the screen at launch.
    pub custom_width: Option<u32>,
    pub custom_height: Option<u32>,
    pub isolation: bool,
    pub skip_integrity_check: bool,
    pub sfpew_plugin_layer: bool,
    pub sfpew_relaxed_context: bool,
    pub zink_prefer_system_driver: bool,
    pub server_ip: Option<String>,
    pub custom_info: String,
    pub control_layout: Option<String>,
}

pub const MIN_RAM_MB: u32 = 256;

impl Default for LaunchSettings {
    fn default() -> Self {
        Self::for_device(3072)
    }
}

impl LaunchSettings {
    pub fn for_device(total_ram_mb: u64) -> Self {
        Self {
            renderer: String::new(),
            driver: String::new(),
            graphics_api: GraphicsApi::Default,
            java_runtime: String::new(),
            jvm_args: String::new(),
            game_args: String::new(),
            ram_mb: ram_for_device(total_ram_mb),
            // First-run default, written once and never recomputed: a low-end
            // device starts at 80%, everything else at 100%. This is a default,
            // not a launch rule; the launch path reads the stored value.
            resolution_ratio: first_run_resolution_ratio(total_ram_mb),
            resolution_rule: ResolutionRule::Percentage,
            custom_width: None,
            custom_height: None,
            isolation: false,
            skip_integrity_check: false,
            sfpew_plugin_layer: false,
            sfpew_relaxed_context: false,
            zink_prefer_system_driver: false,
            server_ip: None,
            custom_info: String::new(),
            control_layout: None,
        }
    }

    pub fn clamped_ram_mb(&self) -> u32 {
        self.ram_mb.max(MIN_RAM_MB)
    }

    /// Resolve the stored ratio into the one a plan may carry: 0 follows the
    /// global setting, and the result is clamped into the range the engine
    /// accepts. Upscaling above 100 is allowed on purpose.
    pub fn effective_resolution_ratio(&self, global_default: u32) -> u32 {
        let chosen = if self.resolution_ratio == UNSET_RESOLUTION_RATIO {
            if global_default == UNSET_RESOLUTION_RATIO {
                DEFAULT_RESOLUTION_RATIO
            } else {
                global_default
            }
        } else {
            self.resolution_ratio
        };
        chosen.clamp(MIN_RESOLUTION_RATIO, MAX_RESOLUTION_RATIO)
    }

    /// The finished render size. The engine does no arithmetic, so this is the
    /// only place the percentage or the custom box turns into pixels.
    pub fn render_size(&self, screen_width: u32, screen_height: u32, global_default: u32) -> (u32, u32) {
        let (width, height) = match self.resolution_rule {
            ResolutionRule::Percentage => {
                let ratio = self.effective_resolution_ratio(global_default) as u64;
                (
                    (screen_width as u64 * ratio / 100) as u32,
                    (screen_height as u64 * ratio / 100) as u32,
                )
            }
            ResolutionRule::Custom => (
                self.custom_width.unwrap_or(screen_width),
                self.custom_height.unwrap_or(screen_height),
            ),
        };
        // Letterbox: never larger than the screen, never zero.
        (width.clamp(1, screen_width.max(1)), height.clamp(1, screen_height.max(1)))
    }
}

/// The read-only launch face of an instance. Every path is resolved here, so the
/// engine never joins a name onto a directory or assumes a layout.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct LaunchTarget {
    pub version_dir_name: String,
    pub game_home: String,
    pub versions_home: String,
    pub version_path: String,
    pub version_json_path: String,
    pub launcher_version_path: String,
    pub client_jar: String,
    pub version_type: VersionType,
    pub settings: LaunchSettings,
    pub quick_play: Option<QuickPlay>,
}

impl InstanceLayout {
    pub fn versions_home(&self) -> PathBuf {
        self.game_dir().join("versions")
    }

    /// The folder for one version. `version_dir_name` is a slug, never display
    /// text; the engine receives this path, never the name to join itself.
    pub fn version_path(&self, version_dir_name: &str) -> PathBuf {
        self.versions_home().join(version_dir_name)
    }

    pub fn version_json_path(&self, version_dir_name: &str) -> PathBuf {
        self.version_path(version_dir_name)
            .join(format!("{version_dir_name}.json"))
    }

    pub fn client_jar(&self, version_dir_name: &str) -> PathBuf {
        self.version_path(version_dir_name)
            .join(format!("{version_dir_name}.jar"))
    }

    pub fn launcher_version_path(&self, version_dir_name: &str) -> PathBuf {
        self.version_path(version_dir_name).join(LAUNCHER_IDENTIFIER)
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum JarLink {
    /// The jar in the instance is the shared jar, one inode, no extra bytes.
    Linked,
    /// Linking was impossible (another filesystem, or one that refuses links), so
    /// the bytes were copied.
    Copied,
}

/// Give this instance the client jar the engine expects at `<name>.jar`, sharing
/// the bytes with the installed version when the filesystem allows it.
///
/// The engine replaces a jar by writing a temp file and renaming it into place,
/// so a hardlink is safe: the rename swaps the directory entry and the shared
/// inode is untouched.
pub fn link_client_jar(shared: &Path, destination: &Path) -> Result<JarLink, InstanceError> {
    if let Some(parent) = destination.parent() {
        fs::create_dir_all(parent)?;
    }
    if destination.exists() {
        fs::remove_file(destination)?;
    }
    match fs::hard_link(shared, destination) {
        Ok(()) => Ok(JarLink::Linked),
        Err(_) => {
            fs::copy(shared, destination)?;
            Ok(JarLink::Copied)
        }
    }
}

impl InstanceConfig {
    /// Change the display name, moving everything that is named after it.
    ///
    /// The engine looks up `<version_path>/<version_dir_name>.json`, so a rename
    /// that only edited a field would leave the instance unlaunchable. The folder,
    /// the `.json`, the `.jar` and the launcher folder all move here.
    pub fn rename(&mut self, instances_root: &Path, new_name: &str) -> Result<(), InstanceError> {
        let new_name = new_name.trim();
        if new_name.is_empty() {
            return Err(InstanceError::EmptyName);
        }
        let new_slug = slug(new_name);
        if new_slug == self.version_dir_name {
            self.name = new_name.to_string();
            self.save(&InstanceLayout::new(instances_root.join(&self.id)))?;
            return Ok(());
        }

        let old_root = instances_root.join(&self.id);
        let new_root = instances_root.join(&new_slug);
        if new_root.exists() {
            return Err(InstanceError::NameTaken);
        }

        let old_version = InstanceLayout::new(&old_root).version_path(&self.version_dir_name);
        let new_version = InstanceLayout::new(&old_root).version_path(&new_slug);
        if old_version.is_dir() {
            fs::rename(&old_version, &new_version)?;
            for extension in ["json", "jar"] {
                let from = new_version.join(format!("{}.{extension}", self.version_dir_name));
                let to = new_version.join(format!("{new_slug}.{extension}"));
                if from.exists() {
                    fs::rename(&from, &to)?;
                }
            }
        }

        fs::rename(&old_root, &new_root)?;
        self.id = new_slug.clone();
        self.version_dir_name = new_slug;
        self.name = new_name.to_string();
        self.save(&InstanceLayout::new(&new_root))
    }

    /// The game directory for a launch: the version path when isolation is on,
    /// else the custom path when set, else the game home.
    pub fn game_dir_for_launch(&self, layout: &InstanceLayout) -> PathBuf {
        if self.settings.isolation {
            return layout.version_path(&self.version_dir_name);
        }
        match &self.custom_game_path {
            Some(path) if !path.trim().is_empty() => PathBuf::from(path),
            _ => match &self.game_home {
                Some(path) if !path.trim().is_empty() => PathBuf::from(path),
                _ => layout.game_dir(),
            },
        }
    }

    /// The read-only launch face the engine receives. Nothing derived at launch
    /// time is in here.
    /// `global_ratio` is the launcher-wide resolution default, used to resolve a
    /// stored 0. The target never carries an unset ratio: a 0 in the plan is a bug.
    pub fn launch_target(
        &self,
        layout: &InstanceLayout,
        version_type: VersionType,
        global_ratio: u32,
    ) -> LaunchTarget {
        let name = &self.version_dir_name;
        let mut settings = self.settings.clone();
        settings.ram_mb = settings.clamped_ram_mb();
        settings.resolution_ratio = settings.effective_resolution_ratio(global_ratio);
        LaunchTarget {
            version_dir_name: name.clone(),
            game_home: self.game_dir_for_launch(layout).to_string_lossy().to_string(),
            versions_home: layout.versions_home().to_string_lossy().to_string(),
            version_path: layout.version_path(name).to_string_lossy().to_string(),
            version_json_path: layout.version_json_path(name).to_string_lossy().to_string(),
            launcher_version_path: layout.launcher_version_path(name).to_string_lossy().to_string(),
            client_jar: layout.client_jar(name).to_string_lossy().to_string(),
            version_type,
            settings,
            quick_play: self.quick_play.clone(),
        }
    }
}

#[cfg(test)]
mod launch_face_tests {
    use super::*;
    use std::io::Write;

    fn temp_root(name: &str) -> PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-launch-face-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&path);
        fs::create_dir_all(&path).unwrap();
        path
    }

    fn write_file(path: &Path, contents: &[u8]) {
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        let mut file = fs::File::create(path).unwrap();
        file.write_all(contents).unwrap();
    }

    #[test]
    fn the_launch_target_resolves_every_path_from_the_slug_not_the_display_name() {
        let root = temp_root("target");
        let mut config =
            InstanceConfig::create("لعبة سندباد", "26.4.1", 3000, "2027-01-01T00:00:00Z").unwrap();
        config.version_dir_name = slug("لعبة سندباد");
        let layout = InstanceLayout::new(root.join(&config.id));
        let target = config.launch_target(&layout, VersionType::Release, 100);

        assert_eq!(target.version_dir_name, "لعبة-سندباد");
        assert!(target.version_path.ends_with("/minecraft/versions/لعبة-سندباد"));
        assert!(target.version_json_path.ends_with("/لعبة-سندباد/لعبة-سندباد.json"));
        assert!(target.client_jar.ends_with("/لعبة-سندباد/لعبة-سندباد.jar"));
        assert!(target.launcher_version_path.ends_with("/لعبة-سندباد/sindbad"));
        assert!(!target.version_path.contains(' '));
        assert_eq!(target.settings.ram_mb, 1024);
        assert_ne!(target.settings.resolution_ratio, 0);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_weak_device_gets_its_profile_once_and_keeps_it() {
        let root = temp_root("globals-weak");
        fs::create_dir_all(&root).unwrap();
        // 3 GB is Moza's own phone, and the reason the profile exists.
        let first = GlobalDefaults::load_or_initialise(&root, 3000);
        assert_eq!(first.resolution_ratio, Some(80));
        assert_eq!(first.sustained_performance, Some(true));
        assert!(first.first_run_profile_applied);
        assert!(GlobalDefaults::path(&root).is_file(), "the profile is stored, not recomputed");

        // A second launch reads the stored file rather than deciding again.
        let second = GlobalDefaults::load_or_initialise(&root, 3000);
        assert_eq!(second, first);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_value_the_person_chose_is_never_overwritten() {
        let root = temp_root("globals-chosen");
        fs::create_dir_all(&root).unwrap();
        let chosen = GlobalDefaults {
            resolution_ratio: Some(100),
            sustained_performance: Some(false),
            first_run_profile_applied: false,
        };
        chosen.save(&root).unwrap();

        // The device is weak, but the person asked for full resolution on a strong
        // profile: the profile may mark itself applied, and must not touch the values.
        let after = GlobalDefaults::load_or_initialise(&root, 3000);
        assert_eq!(after.resolution_ratio, Some(100));
        assert_eq!(after.sustained_performance, Some(false));
        assert!(after.first_run_profile_applied);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_broken_globals_file_is_not_fatal() {
        let root = temp_root("globals-broken");
        fs::create_dir_all(&root).unwrap();
        fs::write(GlobalDefaults::path(&root), "{ not json").unwrap();
        let defaults = GlobalDefaults::load_or_initialise(&root, 6000);
        // A strong device: the profile writes its own values and the file is replaced.
        assert_eq!(defaults.resolution_ratio, Some(100));
        assert_eq!(defaults.sustained_performance, Some(false));
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn ram_is_clamped_on_the_way_into_the_target() {
        let root = temp_root("ram");
        let mut config = InstanceConfig::create("x", "26.4.1", 3000, "").unwrap();
        config.settings.ram_mb = 128;
        let layout = InstanceLayout::new(root.join(&config.id));
        let target = config.launch_target(&layout, VersionType::Release, 100);
        assert_eq!(target.settings.ram_mb, 256);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_game_dir_follows_isolation_then_the_custom_path() {
        let root = temp_root("gamedir");
        let mut config = InstanceConfig::create("g", "26.4.1", 3000, "").unwrap();
        let layout = InstanceLayout::new(root.join(&config.id));

        assert_eq!(config.game_dir_for_launch(&layout), layout.game_dir());

        config.settings.isolation = true;
        assert_eq!(
            config.game_dir_for_launch(&layout),
            layout.version_path(&config.version_dir_name)
        );

        config.settings.isolation = false;
        config.custom_game_path = Some("/sdcard/minecraft".to_string());
        assert_eq!(
            config.game_dir_for_launch(&layout),
            PathBuf::from("/sdcard/minecraft")
        );
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_rename_moves_the_folder_and_the_files_named_after_it() {
        let root = temp_root("rename");
        let mut config = InstanceConfig::create("لعبة", "26.4.1", 3000, "").unwrap();
        let layout = InstanceLayout::new(root.join(&config.id));
        config.save(&layout).unwrap();

        let old_name = config.version_dir_name.clone();
        write_file(&layout.version_json_path(&old_name), b"{}");
        write_file(&layout.client_jar(&old_name), b"jar-bytes");
        write_file(&layout.launcher_version_path(&old_name).join("config.json"), b"{}");

        config.rename(&root, "لعبة ثانية").unwrap();

        let new_layout = InstanceLayout::new(root.join(&config.id));
        assert_eq!(config.id, "لعبة-ثانية");
        assert_eq!(config.version_dir_name, "لعبة-ثانية");
        assert_eq!(config.name, "لعبة ثانية");
        assert!(new_layout.version_json_path("لعبة-ثانية").is_file());
        assert!(new_layout.client_jar("لعبة-ثانية").is_file());
        assert!(new_layout
            .launcher_version_path("لعبة-ثانية")
            .join("config.json")
            .is_file());
        assert!(!layout.version_json_path(&old_name).exists());
        assert!(!root.join(&old_name).exists());
        assert_eq!(
            fs::read(new_layout.client_jar("لعبة-ثانية")).unwrap(),
            b"jar-bytes"
        );
        // the config on disk agrees with the folder
        let reloaded = InstanceConfig::load(&new_layout).unwrap();
        assert_eq!(reloaded.version_dir_name, "لعبة-ثانية");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_rename_onto_an_existing_instance_is_refused() {
        let root = temp_root("rename-clash");
        let mut first = InstanceConfig::create("one", "26.4.1", 3000, "").unwrap();
        let second = InstanceConfig::create("two", "26.4.1", 3000, "").unwrap();
        first.save(&InstanceLayout::new(root.join(&first.id))).unwrap();
        second.save(&InstanceLayout::new(root.join(&second.id))).unwrap();
        assert_eq!(
            first.rename(&root, "two").unwrap_err(),
            InstanceError::NameTaken
        );
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_client_jar_is_hardlinked_and_survives_a_repair() {
        let root = temp_root("link");
        let shared = root.join("shared/client.jar");
        write_file(&shared, b"original-bytes");
        let destination = root.join("instance/versions/x/x.jar");

        assert_eq!(link_client_jar(&shared, &destination).unwrap(), JarLink::Linked);
        assert_eq!(fs::read(&destination).unwrap(), b"original-bytes");

        // The engine repairs a jar by writing a temp file and renaming it into
        // place; the shared inode must be untouched by that.
        let replacement = destination.with_extension("jar.tmp");
        write_file(&replacement, b"repaired-bytes");
        fs::rename(&replacement, &destination).unwrap();

        assert_eq!(fs::read(&shared).unwrap(), b"original-bytes");
        assert_eq!(fs::read(&destination).unwrap(), b"repaired-bytes");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn linking_falls_back_to_a_copy_when_the_source_cannot_be_linked() {
        let root = temp_root("copy");
        let shared = root.join("shared/client.jar");
        write_file(&shared, b"bytes");
        let destination = root.join("instance/x.jar");
        // A directory as the source cannot be linked nor copied as a file, so the
        // call must fail rather than leave a broken jar behind.
        assert!(link_client_jar(&root.join("shared"), &destination).is_err());
        // With a real file it succeeds either way; the copy path is what runs when
        // the filesystems differ, which cannot be simulated on one device.
        assert!(matches!(
            link_client_jar(&shared, &destination).unwrap(),
            JarLink::Linked | JarLink::Copied
        ));
        fs::remove_dir_all(&root).unwrap();
    }
}

#[cfg(test)]
mod resolution_tests {
    use super::*;

    fn settings(ratio: u32) -> LaunchSettings {
        let mut settings = LaunchSettings::for_device(3072);
        settings.resolution_ratio = ratio;
        settings
    }

    #[test]
    fn graphics_api_is_the_options_switch_not_the_renderer() {
        assert_eq!(GraphicsApi::Default.written_value(), Some("default"));
        assert_eq!(GraphicsApi::Opengl.written_value(), Some("opengl"));
        assert_eq!(
            GraphicsApi::DefaultOpengl.written_value(),
            Some("opengl"),
            "default_opengl carries opengl's literal"
        );
        assert_eq!(GraphicsApi::Vulkan.written_value(), Some("vulkan"));
        assert_eq!(GraphicsApi::Auto.written_value(), None, "AUTO writes nothing");
        assert_eq!(
            LaunchSettings::for_device(3000).graphics_api,
            GraphicsApi::Default
        );
    }

    #[test]
    fn the_backend_line_is_quoted_and_named_the_way_the_game_reads_it() {
        assert_eq!(
            graphics_backend_line(GraphicsApi::Opengl, true, None).as_deref(),
            Some("preferredGraphicsBackend:\"opengl\"")
        );
        assert_eq!(
            graphics_backend_line(GraphicsApi::Vulkan, true, Some("opengl")).as_deref(),
            Some("preferredGraphicsBackend:\"vulkan\""),
            "vulkan always replaces what is there"
        );
    }

    #[test]
    fn default_and_default_opengl_only_fill_an_absent_key() {
        assert_eq!(
            graphics_backend_line(GraphicsApi::Default, true, None).as_deref(),
            Some("preferredGraphicsBackend:\"default\"")
        );
        assert_eq!(graphics_backend_line(GraphicsApi::Default, true, Some("opengl")), None);
        assert_eq!(
            graphics_backend_line(GraphicsApi::DefaultOpengl, true, None).as_deref(),
            Some("preferredGraphicsBackend:\"opengl\"")
        );
        assert_eq!(
            graphics_backend_line(GraphicsApi::DefaultOpengl, true, Some("default")),
            None,
            "an existing value is not overwritten"
        );
    }

    #[test]
    fn nothing_is_written_without_the_client_class_or_for_auto() {
        assert_eq!(graphics_backend_line(GraphicsApi::Opengl, false, None), None);
        assert_eq!(graphics_backend_line(GraphicsApi::Vulkan, false, None), None);
        assert_eq!(graphics_backend_line(GraphicsApi::Auto, true, None), None);
        assert_eq!(graphics_backend_line(GraphicsApi::Auto, true, Some("opengl")), None);
    }

    #[test]
    fn the_current_value_is_read_back_out_of_options_txt() {
        let file = "version:1343\npreferredGraphicsBackend:\"vulkan\"\nfov:0.0\n";
        assert_eq!(read_graphics_backend(file).as_deref(), Some("vulkan"));
        assert_eq!(read_graphics_backend("fov:0.0\n"), None);
        assert_eq!(
            read_graphics_backend("preferredGraphicsBackend:\"default\"\n").as_deref(),
            Some("default")
        );
    }

    #[test]
    fn the_first_run_default_is_80_on_low_end_and_100_elsewhere() {
        assert_eq!(LaunchSettings::for_device(2048).resolution_ratio, 80);
        assert_eq!(LaunchSettings::for_device(3584).resolution_ratio, 80);
        assert_eq!(LaunchSettings::for_device(3585).resolution_ratio, 100);
        assert_eq!(LaunchSettings::for_device(8192).resolution_ratio, 100);
        assert_eq!(
            LaunchSettings::for_device(3072).resolution_rule,
            ResolutionRule::Percentage
        );
        assert_eq!(first_run_resolution_ratio(3000), 80);
        assert_eq!(first_run_resolution_ratio(6144), 100);
    }

    #[test]
    fn the_weak_device_profile_is_two_settings_written_once() {
        let mut global = GlobalDefaults::default();
        assert!(global.apply_first_run_profile(3000));
        assert_eq!(global.resolution_ratio, Some(80));
        assert_eq!(global.sustained_performance, Some(true));

        // A second run changes nothing, even on a different device reading.
        assert!(!global.apply_first_run_profile(8192));
        assert_eq!(global.resolution_ratio, Some(80));

        // A strong device gets the plain values and still only once.
        let mut strong = GlobalDefaults::default();
        assert!(strong.apply_first_run_profile(8192));
        assert_eq!(strong.resolution_ratio, Some(100));
        assert_eq!(strong.sustained_performance, Some(false));
        assert!(!strong.apply_first_run_profile(2048));
    }

    #[test]
    fn the_profile_never_overwrites_a_key_the_user_already_set() {
        let mut global = GlobalDefaults {
            resolution_ratio: Some(150),
            sustained_performance: None,
            first_run_profile_applied: false,
        };
        assert!(global.apply_first_run_profile(3000));
        assert_eq!(global.resolution_ratio, Some(150), "the user's value wins");
        assert_eq!(global.sustained_performance, Some(true), "the unset key is filled");
    }

    #[test]
    fn zero_means_unset_and_follows_the_global_setting() {
        assert_eq!(settings(0).effective_resolution_ratio(120), 120);
        assert_eq!(settings(0).effective_resolution_ratio(0), DEFAULT_RESOLUTION_RATIO);
        assert_eq!(settings(100).effective_resolution_ratio(120), 100);
    }

    #[test]
    fn the_range_is_25_to_300_and_upscaling_is_kept() {
        assert_eq!(settings(10).effective_resolution_ratio(80), 25);
        assert_eq!(settings(400).effective_resolution_ratio(80), 300);
        assert_eq!(settings(250).effective_resolution_ratio(80), 250);
        assert_eq!(settings(100).effective_resolution_ratio(80), 100);
    }

    #[test]
    fn a_percentage_turns_into_pixels() {
        let size = settings(80).render_size(2400, 1080, 80);
        assert_eq!(size, (1920, 864));
        let upscaled = settings(200).render_size(1000, 500, 80);
        assert_eq!(upscaled, (1000, 500), "letterboxed to the screen, never larger");
    }

    #[test]
    fn a_custom_box_is_clamped_to_the_screen() {
        let mut custom = settings(0);
        custom.resolution_rule = ResolutionRule::Custom;
        custom.custom_width = Some(4000);
        custom.custom_height = Some(3000);
        assert_eq!(custom.render_size(2400, 1080, 80), (2400, 1080));

        custom.custom_width = Some(1280);
        custom.custom_height = Some(720);
        assert_eq!(custom.render_size(2400, 1080, 80), (1280, 720));

        custom.custom_width = Some(0);
        custom.custom_height = Some(0);
        assert_eq!(custom.render_size(2400, 1080, 80), (1, 1));
    }

#[cfg(test)]
mod instance_lifecycle_tests {
    use super::*;

    fn temp_root(name: &str) -> PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-instance-life-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&path);
        fs::create_dir_all(&path).unwrap();
        path
    }

    #[test]
    fn the_list_puts_the_most_recently_played_first() {
        let root = temp_root("order");
        let first = instance_with_version_files(&root, "First");
        let second = instance_with_version_files(&root, "Second");

        let names = |root: &Path| -> Vec<String> {
            list_instances(root)
                .unwrap()
                .into_iter()
                .map(|row| row.name)
                .collect()
        };
        assert_eq!(names(&root), vec!["First".to_string(), "Second".to_string()]);

        mark_played(&root, &second.id, "2027-01-02T01:00:00Z").unwrap();
        assert_eq!(names(&root), vec!["Second".to_string(), "First".to_string()]);

        mark_played(&root, &first.id, "2027-01-02T02:00:00Z").unwrap();
        assert_eq!(names(&root), vec!["First".to_string(), "Second".to_string()]);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn playing_an_instance_that_is_not_there_changes_nothing() {
        let root = temp_root("played-missing");
        fs::create_dir_all(&root).unwrap();
        assert!(mark_played(&root, "ghost", "2027-01-02T01:00:00Z").is_err());
        assert!(mark_played(&root, "..", "2027-01-02T01:00:00Z").is_err());
        fs::remove_dir_all(&root).unwrap();
    }

    fn options_layout(name: &str) -> (PathBuf, InstanceLayout) {
        let root = temp_root(name);
        let layout = InstanceLayout::new(&root);
        fs::create_dir_all(layout.game_dir()).unwrap();
        (root, layout)
    }

    #[test]
    fn the_graphics_switch_writes_one_quoted_line_and_leaves_the_rest_alone() {
        let (root, layout) = options_layout("graphics-write");
        fs::write(layout.game_dir().join("options.txt"), "fov:0.5\nguiScale:2\n").unwrap();

        let outcome = apply_graphics_backend(&layout, GraphicsApi::Vulkan, true).unwrap();
        assert!(matches!(outcome, GraphicsOutcome::Written(_)));
        assert_eq!(outcome.value(), Some("vulkan"));

        let text = fs::read_to_string(layout.game_dir().join("options.txt")).unwrap();
        assert!(text.contains("fov:0.5"));
        assert!(text.contains("guiScale:2"));
        assert!(text.contains("preferredGraphicsBackend:\"vulkan\""));
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_graphics_switch_replaces_the_key_it_finds() {
        let (root, layout) = options_layout("graphics-replace");
        fs::write(
            layout.game_dir().join("options.txt"),
            "preferredGraphicsBackend:\"default\"\nfov:0.5\n",
        )
        .unwrap();

        apply_graphics_backend(&layout, GraphicsApi::Vulkan, true).unwrap();
        let text = fs::read_to_string(layout.game_dir().join("options.txt")).unwrap();
        assert_eq!(text.matches("preferredGraphicsBackend").count(), 1);
        assert!(text.contains("preferredGraphicsBackend:\"vulkan\""));
        assert!(text.contains("fov:0.5"));
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_graphics_switch_does_nothing_when_the_jar_cannot_read_it() {
        let (root, layout) = options_layout("graphics-nojar");
        let before = "fov:0.5\n";
        fs::write(layout.game_dir().join("options.txt"), before).unwrap();

        let outcome = apply_graphics_backend(&layout, GraphicsApi::Vulkan, false).unwrap();
        assert_eq!(outcome, GraphicsOutcome::JarDoesNotDeclareKey);
        assert_eq!(
            fs::read_to_string(layout.game_dir().join("options.txt")).unwrap(),
            before
        );
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn auto_writes_nothing_and_default_keeps_a_value_that_is_already_there() {
        let (root, layout) = options_layout("graphics-default");
        fs::write(layout.game_dir().join("options.txt"), "fov:0.5\n").unwrap();

        assert_eq!(
            apply_graphics_backend(&layout, GraphicsApi::Auto, true).unwrap(),
            GraphicsOutcome::NothingToWrite
        );
        assert!(!fs::read_to_string(layout.game_dir().join("options.txt"))
            .unwrap()
            .contains("preferredGraphicsBackend"));

        fs::write(
            layout.game_dir().join("options.txt"),
            "preferredGraphicsBackend:\"vulkan\"\n",
        )
        .unwrap();
        let kept = apply_graphics_backend(&layout, GraphicsApi::Default, true).unwrap();
        assert_eq!(kept, GraphicsOutcome::KeptExisting("vulkan".to_string()));
        assert!(fs::read_to_string(layout.game_dir().join("options.txt"))
            .unwrap()
            .contains("\"vulkan\""));

        // default fills an absent key, which is the difference from auto
        fs::write(layout.game_dir().join("options.txt"), "fov:0.5\n").unwrap();
        let filled = apply_graphics_backend(&layout, GraphicsApi::Default, true).unwrap();
        assert_eq!(filled.value(), Some("default"));
        fs::remove_dir_all(&root).unwrap();
    }

    fn instance_with_version_files(root: &Path, name: &str) -> InstanceConfig {
        let config = InstanceConfig::create(name, "26.4.1", 6144, "2027-01-01T00:00:00Z").unwrap();
        let layout = InstanceLayout::new(root.join(&config.id));
        config.save(&layout).unwrap();
        let version_dir = layout.versions_dir().join(&config.version_dir_name);
        fs::create_dir_all(&version_dir).unwrap();
        fs::write(version_dir.join(format!("{}.json", config.version_dir_name)), "{}").unwrap();
        fs::write(version_dir.join(format!("{}.jar", config.version_dir_name)), "jar").unwrap();
        fs::write(layout.game_dir().join("options.txt"), "fov:0.5\n").unwrap();
        config
    }

    #[test]
    fn a_rename_moves_the_folder_the_version_files_and_the_name() {
        let root = temp_root("rename");
        let config = instance_with_version_files(&root, "First");
        let renamed = rename_instance(&root, &config.id, "Second Try").unwrap();

        assert_eq!(renamed.name, "Second Try");
        assert_eq!(renamed.id, "second-try");
        assert!(!root.join("first").exists());
        let layout = InstanceLayout::new(root.join("second-try"));
        assert!(layout.config_path().is_file());
        let version_dir = layout.versions_dir().join("second-try");
        assert!(version_dir.join("second-try.json").is_file());
        assert!(version_dir.join("second-try.jar").is_file());
        assert!(!version_dir.join("first.json").exists());
        // the game folder moves with the instance
        assert!(layout.game_dir().join("options.txt").is_file());

        let reloaded = InstanceConfig::load(&layout).unwrap();
        assert_eq!(reloaded.id, "second-try");
        assert_eq!(reloaded.name, "Second Try");
        assert_eq!(reloaded.version_dir_name, "second-try");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_rename_to_a_name_another_instance_has_is_refused_and_changes_nothing() {
        let root = temp_root("rename-taken");
        let first = instance_with_version_files(&root, "First");
        instance_with_version_files(&root, "Second");

        let error = rename_instance(&root, &first.id, "Second").unwrap_err();
        assert!(matches!(error, InstanceError::NameTaken));
        assert!(root.join("first").is_dir());
        let untouched = InstanceConfig::load(&InstanceLayout::new(root.join("first"))).unwrap();
        assert_eq!(untouched.name, "First");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_rename_to_the_same_name_keeps_the_folder_where_it_is() {
        let root = temp_root("rename-same");
        let config = instance_with_version_files(&root, "First");
        let renamed = rename_instance(&root, &config.id, "First").unwrap();
        assert_eq!(renamed.id, "first");
        assert!(root.join("first").is_dir());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_rename_with_a_blank_name_is_refused() {
        let root = temp_root("rename-blank");
        let config = instance_with_version_files(&root, "First");
        assert!(matches!(
            rename_instance(&root, &config.id, "   ").unwrap_err(),
            InstanceError::EmptyName
        ));
        assert!(root.join("first").is_dir());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_delete_removes_the_instance_and_everything_under_it() {
        let root = temp_root("delete");
        let config = instance_with_version_files(&root, "Doomed");
        let dir = root.join(&config.id);
        assert!(dir.is_dir());
        delete_instance(&root, &config.id).unwrap();
        assert!(!dir.exists());
        assert!(root.is_dir());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_delete_refuses_an_id_that_is_a_path() {
        let root = temp_root("delete-path");
        fs::create_dir_all(root.join("keep")).unwrap();
        for id in ["..", "../keep", "keep/../keep", "", ".", "a\\b"] {
            assert!(delete_instance(&root, id).is_err(), "{id} should be refused");
        }
        assert!(root.join("keep").is_dir());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_delete_of_something_that_is_not_there_removes_nothing() {
        let root = temp_root("delete-missing");
        fs::create_dir_all(&root).unwrap();
        assert!(delete_instance(&root, "ghost").is_err());
        assert!(root.is_dir());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_id_rule_accepts_what_slug_makes_and_refuses_paths() {
        assert!(is_valid_instance_id("second-try"));
        assert!(is_valid_instance_id("instance-1"));
        for id in ["", "..", ".", ".hidden", "a/b", "a\\b"] {
            assert!(!is_valid_instance_id(id), "{id} should be refused");
        }
    }
}
}
