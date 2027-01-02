//! A single version's JSON: libraries, arguments, the asset index pointer, and
//! the `inheritsFrom` merge that Fabric/Forge/NeoForge versions depend on.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

use crate::error::{ManifestError, Result};
use crate::maven::MavenName;
use crate::rules::{self, Rule, RuleContext};

pub const DEFAULT_LIBRARIES_URL: &str = "https://libraries.minecraft.net/";
pub const DEFAULT_ASSETS_URL: &str = "https://resources.download.minecraft.net/";

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct Artifact {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub path: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sha1: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub size: Option<u64>,
    #[serde(default)]
    pub url: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct LibraryDownloads {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub artifact: Option<Artifact>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub classifiers: Option<BTreeMap<String, Artifact>>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct Extract {
    #[serde(default)]
    pub exclude: Vec<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct Library {
    pub name: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub downloads: Option<LibraryDownloads>,
    /// Old-style natives map: `{"linux": "natives-linux"}`.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub natives: Option<BTreeMap<String, String>>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub rules: Option<Vec<Rule>>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub extract: Option<Extract>,
    /// Repository root for libraries that carry no explicit download block.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub url: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum LibraryKind {
    Jar,
    Native,
}

/// The `quickPlay` block a version manifest carries: which of the two quick-play entries the
/// game accepts as an argument. Both default to false, because a version that says nothing
/// here is one where the flag has to be the older `--server`/`--port` pair.
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct QuickPlaySupport {
    #[serde(rename = "isQuickPlaySingleplayer", default)]
    pub singleplayer: bool,
    #[serde(rename = "isQuickPlayMultiplayer", default)]
    pub multiplayer: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ResolvedLibrary {
    pub name: String,
    pub path: String,
    pub url: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sha1: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub size: Option<u64>,
    pub kind: LibraryKind,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct AssetIndexRef {
    pub id: String,
    #[serde(default)]
    pub sha1: Option<String>,
    #[serde(default)]
    pub size: Option<u64>,
    #[serde(rename = "totalSize", default)]
    pub total_size: Option<u64>,
    #[serde(default)]
    pub url: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct JavaVersion {
    #[serde(rename = "majorVersion", default)]
    pub major_version: Option<u32>,
    #[serde(rename = "component", default)]
    pub component: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct Downloads {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub client: Option<Artifact>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub server: Option<Artifact>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(untagged)]
pub enum ArgumentValue {
    One(String),
    Many(Vec<String>),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(untagged)]
pub enum Argument {
    Plain(String),
    Conditional {
        #[serde(default)]
        rules: Vec<Rule>,
        value: ArgumentValue,
    },
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct Arguments {
    #[serde(default)]
    pub game: Vec<Argument>,
    #[serde(default)]
    pub jvm: Vec<Argument>,
}

impl Arguments {
    fn append(&mut self, other: &Arguments) {
        self.game.extend(other.game.iter().cloned());
        self.jvm.extend(other.jvm.iter().cloned());
    }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct VersionJson {
    #[serde(default)]
    pub id: String,
    #[serde(rename = "type", default, skip_serializing_if = "Option::is_none")]
    pub kind: Option<String>,
    #[serde(rename = "mainClass", default, skip_serializing_if = "Option::is_none")]
    pub main_class: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub assets: Option<String>,
    #[serde(rename = "assetIndex", default, skip_serializing_if = "Option::is_none")]
    pub asset_index: Option<AssetIndexRef>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub downloads: Option<Downloads>,
    #[serde(default)]
    pub libraries: Vec<Library>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub arguments: Option<Arguments>,
    #[serde(
        rename = "minecraftArguments",
        default,
        skip_serializing_if = "Option::is_none"
    )]
    pub minecraft_arguments: Option<String>,
    #[serde(rename = "javaVersion", default, skip_serializing_if = "Option::is_none")]
    pub java_version: Option<JavaVersion>,
    /// What this version's own quick play can do. A loader profile carries none, and a
    /// version without it is one the game cannot be told to join a server directly.
    #[serde(rename = "quickPlay", default, skip_serializing_if = "Option::is_none")]
    pub quick_play: Option<QuickPlaySupport>,
    #[serde(rename = "inheritsFrom", default, skip_serializing_if = "Option::is_none")]
    pub inherits_from: Option<String>,
    #[serde(rename = "releaseTime", default, skip_serializing_if = "Option::is_none")]
    pub release_time: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub time: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub logging: Option<serde_json::Value>,
}

impl VersionJson {
    pub fn parse(json: &str) -> Result<Self> {
        let version: VersionJson = serde_json::from_str(json)?;
        if version.id.is_empty() {
            return Err(ManifestError::Missing("id"));
        }
        Ok(version)
    }

    /// Versions from before 1.13 describe their arguments as one string.
    pub fn uses_legacy_arguments(&self) -> bool {
        self.arguments.is_none() && self.minecraft_arguments.is_some()
    }

    /// The arguments this version needs, already filtered by the rules.
    pub fn jvm_arguments(&self, ctx: &RuleContext) -> Vec<String> {
        self.arguments
            .as_ref()
            .map(|arguments| expand(&arguments.jvm, ctx))
            .unwrap_or_default()
    }

    pub fn game_arguments(&self, ctx: &RuleContext) -> Vec<String> {
        if let Some(arguments) = &self.arguments {
            return expand(&arguments.game, ctx);
        }
        self.minecraft_arguments
            .as_ref()
            .map(|legacy| {
                legacy
                    .split_whitespace()
                    .map(|value| value.to_string())
                    .collect()
            })
            .unwrap_or_default()
    }
}

fn expand(arguments: &[Argument], ctx: &RuleContext) -> Vec<String> {
    let mut out = Vec::new();
    for argument in arguments {
        match argument {
            Argument::Plain(value) => out.push(value.clone()),
            Argument::Conditional { rules, value } => {
                if !rules::allowed(&Some(rules.clone()), ctx) {
                    continue;
                }
                match value {
                    ArgumentValue::One(value) => out.push(value.clone()),
                    ArgumentValue::Many(values) => out.extend(values.iter().cloned()),
                }
            }
        }
    }
    out
}

/// Merge a parent version into a child that inherits from it, the way a mod
/// loader's version JSON expects: scalars from the child win, libraries are
/// unioned with the child's copy replacing the parent's, and arguments are
/// appended parent-first so the child can still override.
pub fn merge(parent: &VersionJson, child: &VersionJson) -> VersionJson {
    let mut libraries: Vec<Library> = parent.libraries.clone();
    for library in &child.libraries {
        match libraries.iter_mut().find(|existing| existing.name == library.name) {
            Some(existing) => *existing = library.clone(),
            None => libraries.push(library.clone()),
        }
    }

    let mut arguments = parent.arguments.clone().unwrap_or_default();
    if let Some(child_arguments) = &child.arguments {
        arguments.append(child_arguments);
    }

    VersionJson {
        id: child.id.clone(),
        kind: child.kind.clone().or_else(|| parent.kind.clone()),
        main_class: child.main_class.clone().or_else(|| parent.main_class.clone()),
        assets: child.assets.clone().or_else(|| parent.assets.clone()),
        asset_index: child
            .asset_index
            .clone()
            .or_else(|| parent.asset_index.clone()),
        downloads: child.downloads.clone().or_else(|| parent.downloads.clone()),
        libraries,
        arguments: if arguments.game.is_empty() && arguments.jvm.is_empty() {
            None
        } else {
            Some(arguments)
        },
        minecraft_arguments: child
            .minecraft_arguments
            .clone()
            .or_else(|| parent.minecraft_arguments.clone()),
        java_version: child
            .java_version
            .clone()
            .or_else(|| parent.java_version.clone()),
        inherits_from: None,
        quick_play: None,
        release_time: child
            .release_time
            .clone()
            .or_else(|| parent.release_time.clone()),
        time: child.time.clone().or_else(|| parent.time.clone()),
        logging: child.logging.clone().or_else(|| parent.logging.clone()),
    }
}

/// Everything that has to be on disk for this version, split into plain jars and
/// native archives, with the rules already applied.
pub fn resolve_libraries(version: &VersionJson, ctx: &RuleContext) -> Vec<ResolvedLibrary> {
    let mut resolved = Vec::new();
    for library in &version.libraries {
        if !rules::allowed(&library.rules, ctx) {
            continue;
        }
        let parsed = MavenName::parse(&library.name);
        let base_url = library
            .url
            .clone()
            .unwrap_or_else(|| DEFAULT_LIBRARIES_URL.to_string());

        if let Some(artifact) = library
            .downloads
            .as_ref()
            .and_then(|downloads| downloads.artifact.as_ref())
        {
            if let Some(path) = artifact_path(artifact, parsed.as_ref(), None) {
                resolved.push(ResolvedLibrary {
                    name: library.name.clone(),
                    path,
                    url: artifact.url.clone(),
                    sha1: artifact.sha1.clone(),
                    size: artifact.size,
                    kind: LibraryKind::Jar,
                });
            }
        } else if let Some(parsed) = parsed.as_ref() {
            resolved.push(ResolvedLibrary {
                name: library.name.clone(),
                path: parsed.path(),
                url: format!("{}{}", ensure_slash(&base_url), parsed.path()),
                sha1: None,
                size: None,
                kind: LibraryKind::Jar,
            });
        }

        if let Some(natives) = &library.natives {
            let Some(template) = natives.get(&ctx.os_name) else {
                continue;
            };
            let classifier = template.replace("${arch}", arch_bits(&ctx.arch));
            let from_downloads = library
                .downloads
                .as_ref()
                .and_then(|downloads| downloads.classifiers.as_ref())
                .and_then(|classifiers| classifiers.get(&classifier));
            if let Some(artifact) = from_downloads {
                if let Some(path) = artifact_path(artifact, parsed.as_ref(), Some(&classifier)) {
                    resolved.push(ResolvedLibrary {
                        name: format!("{}:{}", library.name, classifier),
                        path,
                        url: artifact.url.clone(),
                        sha1: artifact.sha1.clone(),
                        size: artifact.size,
                        kind: LibraryKind::Native,
                    });
                }
            } else if let Some(parsed) = parsed.as_ref() {
                let native = parsed.with_classifier(&classifier);
                resolved.push(ResolvedLibrary {
                    name: format!("{}:{}", library.name, classifier),
                    path: native.path(),
                    url: format!("{}{}", ensure_slash(&base_url), native.path()),
                    sha1: None,
                    size: None,
                    kind: LibraryKind::Native,
                });
            }
        }
    }
    resolved
}

fn artifact_path(
    artifact: &Artifact,
    parsed: Option<&MavenName>,
    classifier: Option<&str>,
) -> Option<String> {
    if let Some(path) = &artifact.path {
        return Some(path.clone());
    }
    let parsed = parsed?;
    Some(match classifier {
        Some(classifier) => parsed.with_classifier(classifier).path(),
        None => parsed.path(),
    })
}

fn ensure_slash(url: &str) -> String {
    if url.ends_with('/') {
        url.to_string()
    } else {
        format!("{url}/")
    }
}

/// Mojang writes `${arch}` as 32 or 64.
fn arch_bits(arch: &str) -> &'static str {
    match arch {
        "x86" | "i386" | "i686" | "arm" | "armv7" => "32",
        _ => "64",
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const PARENT: &str = r#"{
      "id": "26.4.1",
      "type": "release",
      "mainClass": "net.minecraft.client.main.Main",
      "assets": "26",
      "assetIndex": {"id": "26", "sha1": "aaaa", "size": 10, "totalSize": 1000,
                     "url": "https://example.invalid/26.json"},
      "downloads": {"client": {"url": "https://example.invalid/client.jar", "sha1": "bbbb", "size": 4242}},
      "javaVersion": {"majorVersion": 21},
      "libraries": [
        {"name": "org.lwjgl:lwjgl:3.3.3", "downloads": {"artifact": {"path": "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar", "url": "https://example.invalid/lwjgl.jar", "sha1": "cccc", "size": 100}}},
        {"name": "org.lwjgl:lwjgl:3.3.3:natives-linux", "downloads": {"artifact": {"path": "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar", "url": "https://example.invalid/lwjgl-natives.jar", "sha1": "dddd", "size": 200}}},
        {"name": "com.example:windows-only:1.0", "rules": [{"action": "allow", "os": {"name": "windows"}}]},
        {"name": "com.example:old-natives:1.0", "natives": {"linux": "natives-linux", "windows": "natives-windows"}, "url": "https://example.invalid/maven/"}
      ],
      "arguments": {
        "game": ["--username", "${auth_player_name}", {"rules": [{"action": "allow", "features": {"has_custom_resolution": true}}], "value": ["--width", "${resolution_width}"]}],
        "jvm": ["-Djava.library.path=${natives_directory}", "-cp", "${classpath}"]
      }
    }"#;

    const CHILD: &str = r#"{
      "id": "fabric-loader-0.16.9-26.4.1",
      "inheritsFrom": "26.4.1",
      "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
      "libraries": [
        {"name": "org.lwjgl:lwjgl:3.3.3", "downloads": {"artifact": {"path": "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar", "url": "https://example.invalid/lwjgl-new.jar", "sha1": "eeee", "size": 111}}},
        {"name": "net.fabricmc:fabric-loader:0.16.9", "downloads": {"artifact": {"path": "net/fabricmc/fabric-loader/0.16.9/fabric-loader-0.16.9.jar", "url": "https://example.invalid/fl.jar", "sha1": "ffff", "size": 300}}}
      ],
      "arguments": {"jvm": ["-DFabricMcEmu=net.minecraft.client.main.Main"], "game": []}
    }"#;

    fn context() -> RuleContext {
        RuleContext::android("aarch64")
    }

    #[test]
    fn a_version_parses_and_reports_its_java_requirement() {
        let version = VersionJson::parse(PARENT).unwrap();
        assert_eq!(version.id, "26.4.1");
        assert_eq!(version.main_class.as_deref(), Some("net.minecraft.client.main.Main"));
        assert_eq!(version.java_version.as_ref().unwrap().major_version, Some(21));
        assert_eq!(version.asset_index.as_ref().unwrap().id, "26");
        assert!(!version.uses_legacy_arguments());
    }

    #[test]
    fn rules_drop_the_windows_library() {
        let version = VersionJson::parse(PARENT).unwrap();
        let resolved = resolve_libraries(&version, &context());
        assert!(resolved.iter().all(|library| !library.name.contains("windows-only")));
        assert!(resolved
            .iter()
            .any(|library| library.path.ends_with("lwjgl-3.3.3.jar")));
        assert!(resolved
            .iter()
            .any(|library| library.path.ends_with("lwjgl-3.3.3-natives-linux.jar")));
    }

    #[test]
    fn old_style_natives_are_resolved_through_the_maven_path() {
        let version = VersionJson::parse(PARENT).unwrap();
        let resolved = resolve_libraries(&version, &context());
        let native = resolved
            .iter()
            .find(|library| {
                library.kind == LibraryKind::Native
                    && library.name.starts_with("com.example:old-natives")
            })
            .expect("the natives entry should be resolved");
        assert_eq!(
            native.path,
            "com/example/old-natives/1.0/old-natives-1.0-natives-linux.jar"
        );
        assert_eq!(
            native.url,
            "https://example.invalid/maven/com/example/old-natives/1.0/old-natives-1.0-natives-linux.jar"
        );
    }

    #[test]
    fn inheritance_keeps_the_parent_libraries_and_the_child_override() {
        let parent = VersionJson::parse(PARENT).unwrap();
        let child = VersionJson::parse(CHILD).unwrap();
        let merged = merge(&parent, &child);
        assert_eq!(merged.id, "fabric-loader-0.16.9-26.4.1");
        assert_eq!(
            merged.main_class.as_deref(),
            Some("net.fabricmc.loader.impl.launch.knot.KnotClient")
        );
        assert_eq!(merged.inherits_from, None);
        assert_eq!(merged.assets.as_deref(), Some("26"));
        assert_eq!(
            merged
                .libraries
                .iter()
                .find(|library| library.name == "org.lwjgl:lwjgl:3.3.3")
                .unwrap()
                .downloads
                .as_ref()
                .unwrap()
                .artifact
                .as_ref()
                .unwrap()
                .url,
            "https://example.invalid/lwjgl-new.jar"
        );
        assert!(merged
            .libraries
            .iter()
            .any(|library| library.name.starts_with("net.fabricmc:fabric-loader")));
        assert_eq!(merged.libraries.len(), 5);
    }

    #[test]
    fn inheritance_appends_arguments_parent_first() {
        let parent = VersionJson::parse(PARENT).unwrap();
        let child = VersionJson::parse(CHILD).unwrap();
        let merged = merge(&parent, &child);
        let jvm = merged.jvm_arguments(&context());
        assert_eq!(jvm[0], "-Djava.library.path=${natives_directory}");
        assert_eq!(jvm.last().unwrap(), "-DFabricMcEmu=net.minecraft.client.main.Main");
    }

    #[test]
    fn feature_gated_arguments_stay_out_unless_the_feature_is_on() {
        let version = VersionJson::parse(PARENT).unwrap();
        let plain = version.game_arguments(&context());
        assert!(plain.contains(&"--username".to_string()));
        assert!(!plain.contains(&"--width".to_string()));

        let with_resolution = context().with_feature("has_custom_resolution", true);
        let wide = version.game_arguments(&with_resolution);
        assert!(wide.contains(&"--width".to_string()));
        assert!(wide.contains(&"${resolution_width}".to_string()));
    }

    #[test]
    fn legacy_versions_split_their_argument_string() {
        let legacy = VersionJson::parse(
            r#"{"id":"1.5.2","minecraftArguments":"--username ${auth_player_name} --gameDir ${game_directory}"}"#,
        )
        .unwrap();
        assert!(legacy.uses_legacy_arguments());
        let arguments = legacy.game_arguments(&context());
        assert_eq!(
            arguments,
            vec![
                "--username".to_string(),
                "${auth_player_name}".to_string(),
                "--gameDir".to_string(),
                "${game_directory}".to_string()
            ]
        );
    }

    /// Every camelCase key a real version file carries has to land in its field.
    ///
    /// This exists because `quickPlay` did not: VersionJson has no container-level
    /// rename_all, so a snake_case field with no explicit rename is a key serde ignores and
    /// a value that silently stays None. The fixture is shaped like a real manifest with the
    /// keys the game writes, and each assertion is about a value visibly present in it.
    #[test]
    fn a_real_shaped_version_file_fills_every_camel_case_field() {
        let json = r#"{
          "id": "26.4.1",
          "type": "release",
          "mainClass": "net.minecraft.client.main.Main",
          "assetIndex": {"id": "26", "url": "https://example.invalid/26.json", "sha1": "aa", "size": 12},
          "downloads": {"client": {"url": "https://example.invalid/client.jar", "sha1": "bb", "size": 1000}},
          "javaVersion": {"majorVersion": 21},
          "quickPlay": {"isQuickPlayMultiplayer": true, "isQuickPlaySingleplayer": true},
          "inheritsFrom": "25.4",
          "releaseTime": "2026-12-01T10:00:00+00:00",
          "time": "2026-12-01T10:00:00+00:00",
          "libraries": [],
          "arguments": {"game": ["--username", "${auth_player_name}"], "jvm": ["-cp", "${classpath}"]}
        }"#;
        let version = VersionJson::parse(json).unwrap();
        assert_eq!(version.main_class.as_deref(), Some("net.minecraft.client.main.Main"));
        assert!(version.asset_index.is_some());
        assert!(version.downloads.is_some());
        assert_eq!(version.java_version.as_ref().and_then(|j| j.major_version), Some(21));
        assert_eq!(
            version.quick_play,
            Some(QuickPlaySupport { singleplayer: true, multiplayer: true })
        );
        assert_eq!(version.inherits_from.as_deref(), Some("25.4"));
        assert!(version.release_time.is_some());
        assert!(version.arguments.is_some());
    }

    #[test]
    fn a_version_without_an_id_is_refused() {
        assert_eq!(
            VersionJson::parse(r#"{"mainClass":"x"}"#).unwrap_err(),
            ManifestError::Missing("id")
        );
    }
}
