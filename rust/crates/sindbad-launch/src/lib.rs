//! Turning a version's metadata plus a chosen instance into the exact command
//! line the JVM is started with. No process is spawned here: this crate only
//! decides what the arguments are, so the decision is testable on the host.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

use sindbad_manifest::rules::RuleContext;
use sindbad_manifest::VersionJson;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum LaunchError {
    MissingMainClass,
    MissingPlaceholder(String),
}

impl std::fmt::Display for LaunchError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            LaunchError::MissingMainClass => write!(f, "the version has no main class"),
            LaunchError::MissingPlaceholder(name) => write!(f, "unknown placeholder: ${{{name}}}"),
        }
    }
}

impl std::error::Error for LaunchError {}

// deny_unknown_fields: this struct is filled from JSON the app writes in the same build, so
// a key nobody declared is a mismatch between the two sides rather than a newer app talking to
// an older core. Failing on it is how the next `quickPlay` gets caught at the wire instead of
// becoming a default nobody notices.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct LaunchContext {
    pub player_name: String,
    pub uuid: String,
    pub access_token: String,
    #[serde(default)]
    pub user_type: String,
    pub game_dir: String,
    pub assets_dir: String,
    pub asset_index: String,
    pub natives_dir: String,
    pub classpath: Vec<String>,
    pub ram_mb: u32,
    #[serde(default = "default_launcher_name")]
    pub launcher_name: String,
    #[serde(default)]
    pub launcher_version: String,
    pub version_name: String,
    #[serde(default)]
    pub version_type: String,
    #[serde(default)]
    pub width: u32,
    #[serde(default)]
    pub height: u32,
    #[serde(default)]
    pub clientid: String,
    #[serde(default)]
    pub xuid: String,
    #[serde(default)]
    pub extra_jvm_args: Vec<String>,
    #[serde(default)]
    pub extra_game_args: Vec<String>,
    /// The address to join straight away, as the server list wrote it. One launch only: the
    /// app clears it at the handover, so a later Play does not silently rejoin a server.
    #[serde(default)]
    pub quick_play: Option<String>,
}

fn default_launcher_name() -> String {
    "Sindbad".to_string()
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LaunchPlan {
    pub main_class: String,
    pub classpath: Vec<String>,
    pub jvm_args: Vec<String>,
    pub game_args: Vec<String>,
}

impl LaunchPlan {
    /// The full argv, with the classpath and main class in place, ready for the
    /// JVM launcher.
    pub fn argv(&self) -> Vec<String> {
        let mut argv = self.jvm_args.clone();
        argv.push(self.main_class.clone());
        argv.extend(self.game_args.iter().cloned());
        argv
    }
}

/// The port a server address means when it names none.
const DEFAULT_PORT: u16 = 25565;

/// A host name or address a person could actually have typed: no spaces, and nothing that
/// cannot appear in one. This is the last check before the argument is built; the server list
/// refuses a bad address when it is saved, so reaching here with one means the config was
/// edited by hand.
fn valid_host(host: &str) -> bool {
    !host.is_empty()
        && host
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == '_')
}

/// Split `host`, `host:port`, `[v6]` or `[v6]:port` the way the game's own connect field does.
///
/// Returns None for anything the game could not split: an empty host, a bracketed address
/// with no closing bracket, a port that is not a number, or a bare IPv6 with several colons,
/// which is the case a person hits by pasting an address without its brackets.
fn parse_server_address(address: &str) -> Option<(String, Option<u16>)> {
    let address = address.trim();
    if address.is_empty() {
        return None;
    }
    if let Some(rest) = address.strip_prefix('[') {
        let (host, tail) = rest.split_once(']')?;
        if host.is_empty() {
            return None;
        }
        // A bracketed address is an IPv6 literal: colons are expected there.
        return match tail {
            "" => Some((host.to_string(), None)),
            tail => {
                let port = tail.strip_prefix(':')?;
                Some((host.to_string(), Some(port.parse().ok()?)))
            }
        };
    }
    match address.matches(':').count() {
        0 => valid_host(address).then(|| (address.to_string(), None)),
        1 => {
            let (host, port) = address.rsplit_once(':')?;
            if !valid_host(host) {
                return None;
            }
            Some((host.to_string(), Some(port.parse().ok()?)))
        }
        // Several colons and no brackets: an IPv6 literal, which is a real address a person
        // can paste. Bracket it and let the default port apply, rather than dropping the join
        // silently: `[::1]:25565` is what `::1` means, and the game splits the bracketed form.
        _ => {
            // `::` is the compressed form, so an empty segment is normal here.
            let parts: Vec<&str> = address.split(':').collect();
            let is_ipv6 = parts.len() >= 3
                && parts.iter().all(|part| {
                    part.len() <= 4 && part.chars().all(|c| c.is_ascii_hexdigit())
                });
            if is_ipv6 {
                Some((format!("[{address}]"), None))
            } else {
                None
            }
        }
    }
}

fn variables(version: &VersionJson, ctx: &LaunchContext) -> BTreeMap<String, String> {
    let classpath = ctx.classpath.join(":");
    let mut vars = BTreeMap::new();
    vars.insert("auth_player_name".to_string(), ctx.player_name.clone());
    vars.insert("auth_uuid".to_string(), ctx.uuid.clone());
    vars.insert("auth_access_token".to_string(), ctx.access_token.clone());
    vars.insert("auth_session".to_string(), ctx.access_token.clone());
    vars.insert("user_type".to_string(), ctx.user_type.clone());
    vars.insert("clientid".to_string(), ctx.clientid.clone());
    vars.insert("auth_xuid".to_string(), ctx.xuid.clone());
    vars.insert("game_directory".to_string(), ctx.game_dir.clone());
    vars.insert("game_assets".to_string(), ctx.assets_dir.clone());
    vars.insert("assets_root".to_string(), ctx.assets_dir.clone());
    vars.insert("assets_index_name".to_string(), ctx.asset_index.clone());
    vars.insert("natives_directory".to_string(), ctx.natives_dir.clone());
    vars.insert("launcher_name".to_string(), ctx.launcher_name.clone());
    vars.insert("launcher_version".to_string(), ctx.launcher_version.clone());
    vars.insert("version_name".to_string(), ctx.version_name.clone());
    vars.insert("version_type".to_string(), ctx.version_type.clone());
    vars.insert("classpath".to_string(), classpath);
    vars.insert("classpath_separator".to_string(), ":".to_string());
    vars.insert("library_directory".to_string(), String::new());
    vars.insert("resolution_width".to_string(), ctx.width.to_string());
    vars.insert("resolution_height".to_string(), ctx.height.to_string());
    vars.insert("user_properties".to_string(), "{}".to_string());
    let _ = version;
    vars
}

/// Replace every `${name}` with its value. An unknown placeholder is left as it
/// is rather than dropped: a broken argument that still reads is easier to
/// diagnose than one that silently vanished.
fn substitute(value: &str, vars: &BTreeMap<String, String>) -> String {
    let mut out = String::with_capacity(value.len());
    let mut rest = value;
    while let Some(start) = rest.find("${") {
        out.push_str(&rest[..start]);
        let after = &rest[start + 2..];
        match after.find('}') {
            Some(end) => {
                let name = &after[..end];
                match vars.get(name) {
                    Some(replacement) => out.push_str(replacement),
                    None => {
                        out.push_str("${");
                        out.push_str(name);
                        out.push('}');
                    }
                }
                rest = &after[end + 1..];
            }
            None => {
                out.push_str(&rest[start..]);
                rest = "";
            }
        }
    }
    out.push_str(rest);
    out
}

pub fn build(
    version: &VersionJson,
    ctx: &LaunchContext,
    rule_ctx: &RuleContext,
) -> Result<LaunchPlan, LaunchError> {
    let main_class = version
        .main_class
        .clone()
        .ok_or(LaunchError::MissingMainClass)?;
    let vars = variables(version, ctx);

    let mut jvm_args: Vec<String> = version
        .jvm_arguments(rule_ctx)
        .iter()
        .map(|argument| substitute(argument, &vars))
        .collect();

    // The heap belongs to the instance, not to the version JSON, so it is set
    // here and any heap flag the metadata carried is dropped.
    jvm_args.retain(|argument| {
        !argument.starts_with("-Xmx") && !argument.starts_with("-Xms")
    });
    let heap = ctx.ram_mb.max(256);
    let initial = (heap / 2).clamp(256, 1024);
    jvm_args.insert(0, format!("-Xmx{heap}M"));
    jvm_args.insert(1, format!("-Xms{initial}M"));

    for extra in &ctx.extra_jvm_args {
        if !jvm_args.contains(extra) {
            jvm_args.push(extra.clone());
        }
    }

    let mut game_args: Vec<String> = version
        .game_arguments(rule_ctx)
        .iter()
        .map(|argument| substitute(argument, &vars))
        .collect();
    // Quick play, before the instance's own extra arguments so a person's own `--server`
    // still wins if they set one. The flag depends on what the version says it accepts: a
    // version that declares quick play multiplayer gets `--quickPlayMultiplayer`, and
    // anything else gets the older pair, which every version understands. 10.8.11 does the
    // same in LaunchArgs.addQuickPlayServer.
    if let Some(address) = ctx.quick_play.as_deref().filter(|value| !value.trim().is_empty()) {
        match parse_server_address(address) {
            Some((host, port)) => {
                let port = port.unwrap_or(DEFAULT_PORT);
                if version
                    .quick_play
                    .as_ref()
                    .is_some_and(|support| support.multiplayer)
                {
                    game_args.push("--quickPlayMultiplayer".to_string());
                    game_args.push(format!("{host}:{port}"));
                } else {
                    game_args.push("--server".to_string());
                    game_args.push(host);
                    game_args.push("--port".to_string());
                    game_args.push(port.to_string());
                }
            }
            // An address the game could not split is not a launch to refuse: the person
            // gets the game, without the join, which is what 10.8.11 does too.
            None => {}
        }
    }
    for extra in &ctx.extra_game_args {
        if !game_args.contains(extra) {
            game_args.push(extra.clone());
        }
    }

    Ok(LaunchPlan {
        main_class,
        classpath: ctx.classpath.clone(),
        jvm_args,
        game_args,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const VERSION: &str = r#"{
      "id": "26.4.1",
      "type": "release",
      "mainClass": "net.minecraft.client.main.Main",
      "libraries": [],
      "arguments": {
        "jvm": ["-Djava.library.path=${natives_directory}", "-Djna.tmpdir=${natives_directory}", "-cp", "${classpath}", "-Xmx2G"],
        "game": ["--username", "${auth_player_name}", "--version", "${version_name}", "--gameDir", "${game_directory}", "--assetsDir", "${assets_root}", "--assetIndex", "${assets_index_name}", "--uuid", "${auth_uuid}", "--accessToken", "${auth_access_token}", "--userType", "${user_type}",
                  {"rules": [{"action": "allow", "features": {"has_custom_resolution": true}}], "value": ["--width", "${resolution_width}", "--height", "${resolution_height}"]}]
      }
    }"#;

    fn context() -> LaunchContext {
        LaunchContext {
            player_name: "Moza".to_string(),
            uuid: "00000000-0000-0000-0000-000000000001".to_string(),
            access_token: "token-value".to_string(),
            user_type: "msa".to_string(),
            game_dir: "/data/minecraft".to_string(),
            assets_dir: "/data/minecraft/assets".to_string(),
            asset_index: "26".to_string(),
            natives_dir: "/data/minecraft/natives/26.4.1".to_string(),
            classpath: vec![
                "/data/minecraft/libraries/a.jar".to_string(),
                "/data/minecraft/versions/26.4.1/26.4.1.jar".to_string(),
            ],
            ram_mb: 1024,
            launcher_name: "Sindbad".to_string(),
            launcher_version: "0.1.0".to_string(),
            version_name: "26.4.1".to_string(),
            version_type: "release".to_string(),
            width: 1280,
            height: 720,
            clientid: "cid".to_string(),
            xuid: "xuid".to_string(),
            extra_jvm_args: vec!["-Dfile.encoding=UTF-8".to_string()],
            extra_game_args: Vec::new(),
            quick_play: None,
        }
    }

    #[test]
    fn placeholders_are_replaced_with_instance_values() {
        let version = VersionJson::parse(VERSION).unwrap();
        let plan = build(&version, &context(), &RuleContext::android("aarch64")).unwrap();
        assert_eq!(plan.main_class, "net.minecraft.client.main.Main");
        assert!(plan
            .jvm_args
            .contains(&"-Djava.library.path=/data/minecraft/natives/26.4.1".to_string()));
        assert!(plan.jvm_args.contains(&"-cp".to_string()));
        assert!(plan.jvm_args.contains(&"/data/minecraft/libraries/a.jar:/data/minecraft/versions/26.4.1/26.4.1.jar".to_string()));
        assert!(plan.game_args.contains(&"Moza".to_string()));
        assert!(plan.game_args.contains(&"/data/minecraft".to_string()));
        assert!(plan.game_args.contains(&"token-value".to_string()));
    }

    #[test]
    fn the_instance_heap_replaces_the_metadata_heap() {
        let version = VersionJson::parse(VERSION).unwrap();
        let plan = build(&version, &context(), &RuleContext::android("aarch64")).unwrap();
        assert_eq!(plan.jvm_args[0], "-Xmx1024M");
        assert_eq!(plan.jvm_args[1], "-Xms512M");
        assert!(!plan.jvm_args.iter().any(|argument| argument == "-Xmx2G"));
    }

    #[test]
    fn extra_arguments_are_added_once() {
        let version = VersionJson::parse(VERSION).unwrap();
        let mut ctx = context();
        ctx.extra_jvm_args.push("-Dfile.encoding=UTF-8".to_string());
        let plan = build(&version, &ctx, &RuleContext::android("aarch64")).unwrap();
        assert_eq!(
            plan.jvm_args
                .iter()
                .filter(|argument| *argument == "-Dfile.encoding=UTF-8")
                .count(),
            1
        );
    }

    #[test]
    fn a_version_without_a_main_class_is_an_error() {
        let version = VersionJson::parse(r#"{"id":"x"}"#).unwrap();
        assert_eq!(
            build(&version, &context(), &RuleContext::android("aarch64")).unwrap_err(),
            LaunchError::MissingMainClass
        );
    }

    /// Quick play: the flag depends on what the version says it accepts, and an address the
    /// game could not split produces no arguments at all rather than a broken one.
    #[test]
    fn quick_play_becomes_the_flag_the_version_accepts() {
        let mut ctx = context();
        ctx.quick_play = Some("play.example.net:25566".to_string());

        // A version that declares quick play multiplayer gets the modern flag.
        let mut version = VersionJson::parse(VERSION).unwrap();
        version.quick_play = Some(sindbad_manifest::version::QuickPlaySupport {
            singleplayer: false,
            multiplayer: true,
        });
        let plan = build(&version, &ctx, &RuleContext::android("aarch64")).unwrap();
        let joined = plan.game_args.join(" ");
        assert!(joined.contains("--quickPlayMultiplayer play.example.net:25566"), "{joined}");

        // One that does not gets the pair every version understands, with the default port.
        ctx.quick_play = Some("play.example.net".to_string());
        version.quick_play = None;
        let plan = build(&version, &ctx, &RuleContext::android("aarch64")).unwrap();
        let joined = plan.game_args.join(" ");
        assert!(joined.contains("--server play.example.net --port 25565"), "{joined}");

        // A bare IPv6 is a real address a person can paste: it is bracketed and given the
        // default port rather than dropped, because a join that silently does not happen is
        // the same failure as a card that invents a cause.
        ctx.quick_play = Some("2606:4700::1111".to_string());
        let plan = build(&version, &ctx, &RuleContext::android("aarch64")).unwrap();
        let joined = plan.game_args.join(" ");
        assert!(joined.contains("--server [2606:4700::1111] --port 25565"), "{joined}");

        // What is still dropped, and only this: something that is not an address at all.
        ctx.quick_play = Some("not an address".to_string());
        let plan = build(&version, &ctx, &RuleContext::android("aarch64")).unwrap();
        let joined = plan.game_args.join(" ");
        assert!(!joined.contains("--server"), "{joined}");
    }

    #[test]
    fn the_argv_puts_the_main_class_after_the_jvm_arguments() {
        let version = VersionJson::parse(VERSION).unwrap();
        let plan = build(&version, &context(), &RuleContext::android("aarch64")).unwrap();
        let argv = plan.argv();
        let main_index = argv
            .iter()
            .position(|argument| argument == "net.minecraft.client.main.Main")
            .unwrap();
        assert_eq!(argv[main_index + 1], "--username");
        assert!(argv[..main_index].iter().all(|argument| argument.starts_with('-')
            || argument.starts_with('/')
            || argument.contains(".jar")
            || argument == "cp"));
    }

    #[test]
    fn an_unknown_placeholder_is_left_readable() {
        let vars = BTreeMap::new();
        assert_eq!(substitute("--foo ${unknown}", &vars), "--foo ${unknown}");
        assert_eq!(substitute("no placeholders", &vars), "no placeholders");
        assert_eq!(substitute("${unclosed", &vars), "${unclosed");
    }
}
