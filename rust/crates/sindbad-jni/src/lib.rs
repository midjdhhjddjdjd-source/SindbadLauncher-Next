//! The bridge between the Android UI and the Rust core.
//!
//! The boundary is deliberately JSON in / JSON out. Strings are cheap to move
//! across JNI, they keep the surface small (no object graphs, no lifetimes), and
//! every function below can be exercised on the host without an Android device.
//! The `Java_...` wrappers at the bottom only marshal strings and numbers.

use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};

use serde::{Deserialize, Serialize};

use sindbad_download::{format_bytes, InstallSession, Progress};
use sindbad_instance::{InstanceConfig, InstanceLayout};
use sindbad_manifest::rules::RuleContext;
use sindbad_manifest::{VersionFilter, VersionJson, VersionManifest};
use sindbad_launch::{LaunchContext, LaunchPlan};

pub mod jni_bridge;

pub(crate) fn error_reply(message: &str) -> String {
    serde_json::json!({ "ok": false, "error": message }).to_string()
}

#[derive(Debug, Serialize)]
struct VersionRow {
    id: String,
    kind: String,
    #[serde(rename = "releaseTime")]
    release_time: String,
    url: String,
}

#[derive(Debug, Serialize)]
struct VersionListReply {
    ok: bool,
    #[serde(rename = "latestRelease")]
    latest_release: String,
    #[serde(rename = "latestSnapshot")]
    latest_snapshot: String,
    total: usize,
    versions: Vec<VersionRow>,
}

/// Parse the Mojang manifest and return the rows the version screen shows.
pub fn version_list(manifest_json: &str, filter_json: &str) -> String {
    let manifest = match VersionManifest::parse(manifest_json) {
        Ok(manifest) => manifest,
        Err(error) => return error_reply(&error.to_string()),
    };
    let filter: VersionFilter = if filter_json.trim().is_empty() {
        VersionFilter::all()
    } else {
        match serde_json::from_str(filter_json) {
            Ok(filter) => filter,
            Err(error) => return error_reply(&format!("invalid filter: {error}")),
        }
    };
    let selected = manifest.select(&filter);
    let reply = VersionListReply {
        ok: true,
        latest_release: manifest.latest.release.clone(),
        latest_snapshot: manifest.latest.snapshot.clone(),
        total: selected.len(),
        versions: selected
            .into_iter()
            .map(|entry| VersionRow {
                id: entry.id,
                kind: entry.kind.as_str().to_string(),
                release_time: entry.release_time,
                url: entry.url,
            })
            .collect(),
    };
    serde_json::to_string(&reply).unwrap_or_else(|error| error_reply(&error.to_string()))
}

#[derive(Debug, Deserialize)]
struct PlanRequest {
    #[serde(default = "default_arch")]
    arch: String,
}

fn default_arch() -> String {
    "aarch64".to_string()
}

#[derive(Debug, Serialize)]
struct PlanReply {
    ok: bool,
    #[serde(rename = "totalBytes")]
    total_bytes: u64,
    tasks: usize,
    plan: sindbad_download::DownloadPlan,
}

/// Build the download plan for a version. `asset_index_json` is the index file
/// the launcher already fetched; an empty string means "no assets yet".
pub fn install_plan(version_json: &str, request_json: &str, asset_index_json: &str) -> String {
    let version = match VersionJson::parse(version_json) {
        Ok(version) => version,
        Err(error) => return error_reply(&error.to_string()),
    };
    let request: PlanRequest = if request_json.trim().is_empty() {
        PlanRequest {
            arch: default_arch(),
        }
    } else {
        match serde_json::from_str(request_json) {
            Ok(request) => request,
            Err(error) => return error_reply(&format!("invalid request: {error}")),
        }
    };
    let index = if asset_index_json.trim().is_empty() {
        None
    } else {
        match sindbad_manifest::AssetIndexFile::parse(asset_index_json) {
            Ok(index) => Some(index),
            Err(error) => return error_reply(&error.to_string()),
        }
    };
    let ctx = RuleContext::android(&request.arch);
    let plan = sindbad_download::plan_for_version(&version, &ctx, index.as_ref());
    let reply = PlanReply {
        ok: true,
        total_bytes: plan.total_bytes,
        tasks: plan.len(),
        plan,
    };
    serde_json::to_string(&reply).unwrap_or_else(|error| error_reply(&error.to_string()))
}

/// Build the launch plan. Milestone 2 starts the JVM with this; the same call
/// already backs the log line that shows what would be launched.
pub fn launch_plan(version_json: &str, context_json: &str) -> String {
    let version = match VersionJson::parse(version_json) {
        Ok(version) => version,
        Err(error) => return error_reply(&error.to_string()),
    };
    let context: LaunchContext = match serde_json::from_str(context_json) {
        Ok(context) => context,
        Err(error) => return error_reply(&format!("invalid launch context: {error}")),
    };
    let rule_ctx = RuleContext::android(&default_arch());
    match sindbad_launch::build(&version, &context, &rule_ctx) {
        Ok(plan) => serde_json::json!({
            "ok": true,
            "mainClass": plan.main_class,
            "jvmArgs": plan.jvm_args,
            "gameArgs": plan.game_args,
            "argv": plan.argv(),
        })
        .to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

#[derive(Debug, Serialize)]
struct ProgressReply {
    ok: bool,
    progress: Progress,
}

/// Sessions live in the process, keyed by an id the UI holds.
fn sessions() -> &'static Mutex<HashMap<u64, InstallSession>> {
    static SESSIONS: OnceLock<Mutex<HashMap<u64, InstallSession>>> = OnceLock::new();
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn next_session_id() -> u64 {
    use std::sync::atomic::{AtomicU64, Ordering};
    static NEXT: AtomicU64 = AtomicU64::new(1);
    NEXT.fetch_add(1, Ordering::Relaxed)
}

pub fn session_begin(plan_json: &str) -> String {
    let plan: sindbad_download::DownloadPlan = match serde_json::from_str(plan_json) {
        Ok(plan) => plan,
        Err(error) => return error_reply(&format!("invalid plan: {error}")),
    };
    let id = next_session_id();
    let session = InstallSession::new(plan);
    let progress = session.progress();
    if let Ok(mut map) = sessions().lock() {
        map.insert(id, session);
    }
    serde_json::json!({ "ok": true, "session": id, "progress": progress }).to_string()
}

fn with_session<F>(id: u64, change: F) -> String
where
    F: FnOnce(&mut InstallSession) -> Result<(), sindbad_download::DownloadError>,
{
    let mut map = match sessions().lock() {
        Ok(map) => map,
        Err(_) => return error_reply("the session table is poisoned"),
    };
    let Some(session) = map.get_mut(&id) else {
        return error_reply("unknown install session");
    };
    match change(session) {
        Ok(()) => {
            let reply = ProgressReply {
                ok: true,
                progress: session.progress(),
            };
            serde_json::to_string(&reply).unwrap_or_else(|error| error_reply(&error.to_string()))
        }
        Err(error) => error_reply(&error.to_string()),
    }
}

pub fn session_add_bytes(id: u64, task_id: &str, bytes: u64) -> String {
    with_session(id, |session| session.add_bytes(task_id, bytes))
}

pub fn session_set_size(id: u64, task_id: &str, size: u64) -> String {
    with_session(id, |session| session.set_size(task_id, size))
}

pub fn session_finish(id: u64, task_id: &str) -> String {
    with_session(id, |session| session.finish(task_id))
}

pub fn session_fail(id: u64, task_id: &str, message: &str) -> String {
    with_session(id, |session| session.fail(task_id, message))
}

pub fn session_progress(id: u64) -> String {
    let map = match sessions().lock() {
        Ok(map) => map,
        Err(_) => return error_reply("the session table is poisoned"),
    };
    match map.get(&id) {
        Some(session) => {
            let reply = ProgressReply {
                ok: true,
                progress: session.progress(),
            };
            serde_json::to_string(&reply).unwrap_or_else(|error| error_reply(&error.to_string()))
        }
        None => error_reply("unknown install session"),
    }
}

pub fn session_end(id: u64) {
    if let Ok(mut map) = sessions().lock() {
        map.remove(&id);
    }
}

/// Create an instance on disk and return its config.
pub fn instance_create(
    root: &str,
    name: &str,
    version_id: &str,
    total_ram_mb: u64,
    now: &str,
) -> String {
    let config = match InstanceConfig::create(name, version_id, total_ram_mb, now) {
        Ok(config) => config,
        Err(error) => return error_reply(&error.to_string()),
    };
    let layout = InstanceLayout::new(std::path::Path::new(root).join(&config.id));
    if let Err(error) = config.save(&layout) {
        return error_reply(&error.to_string());
    }
    serde_json::json!({ "ok": true, "instance": config }).to_string()
}

pub fn instance_list(root: &str) -> String {
    match sindbad_instance::list_instances(std::path::Path::new(root)) {
        Ok(instances) => serde_json::json!({ "ok": true, "instances": instances }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

pub fn instance_size(root: &str, id: &str) -> String {
    let layout = InstanceLayout::new(std::path::Path::new(root).join(id));
    let bytes = sindbad_instance::dir_size(&layout.game_dir());
    serde_json::json!({ "ok": true, "bytes": bytes, "label": format_bytes(bytes) }).to_string()
}

pub fn verify_file(path: &str, expected_sha1: &str) -> String {
    match sindbad_hash::verify_file(std::path::Path::new(path), expected_sha1) {
        Ok(matches) => serde_json::json!({ "ok": true, "matches": matches }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

pub fn format_size(bytes: u64) -> String {
    format_bytes(bytes)
}

pub fn launch_plan_to_json(plan: &LaunchPlan) -> String {
    serde_json::json!({ "ok": true, "plan": plan }).to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    const MANIFEST: &str = r#"{
      "latest": {"release": "26.4.1", "snapshot": "26.5-snapshot-1"},
      "versions": [
        {"id": "26.4.1", "type": "release", "url": "https://example.invalid/26.4.1.json", "releaseTime": "2026-12-20T10:00:00+00:00"},
        {"id": "26.5-snapshot-1", "type": "snapshot", "url": "https://example.invalid/snap.json", "releaseTime": "2026-12-28T10:00:00+00:00"}
      ]
    }"#;

    const VERSION: &str = r#"{
      "id": "26.4.1",
      "type": "release",
      "mainClass": "net.minecraft.client.main.Main",
      "assetIndex": {"id": "26", "url": "https://example.invalid/26.json", "sha1": "aa", "size": 12},
      "downloads": {"client": {"url": "https://example.invalid/client.jar", "sha1": "bb", "size": 1000}},
      "libraries": [
        {"name": "org.lwjgl:lwjgl:3.3.3", "downloads": {"artifact": {"path": "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar", "url": "https://example.invalid/lwjgl.jar", "sha1": "cc", "size": 500}}}
      ],
      "arguments": {"jvm": ["-cp", "${classpath}"], "game": ["--username", "${auth_player_name}"]}
    }"#;

    const ASSETS: &str = r#"{"objects":{"icons/icon_16x16.png":{"hash":"a1b2c3d4e5f60718293a4b5c6d7e8f9012345678","size":512}}}"#;

    #[test]
    fn the_version_list_reply_carries_the_rows_the_ui_needs() {
        let reply = version_list(MANIFEST, r#"{"kinds":["release"]}"#);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true);
        assert_eq!(value["latestRelease"], "26.4.1");
        assert_eq!(value["total"], 1);
        assert_eq!(value["versions"][0]["id"], "26.4.1");
        assert_eq!(value["versions"][0]["kind"], "release");
    }

    #[test]
    fn a_broken_manifest_comes_back_as_an_error_reply_not_a_panic() {
        let reply = version_list("{not json", "");
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], false);
        assert!(value["error"].as_str().unwrap().contains("invalid JSON"));
    }

    #[test]
    fn the_install_plan_counts_the_client_the_library_and_the_assets() {
        let reply = install_plan(VERSION, r#"{"arch":"aarch64"}"#, ASSETS);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true);
        assert_eq!(value["totalBytes"], 1000 + 12 + 500 + 512);
        assert_eq!(value["tasks"], 4);
        let paths: Vec<&str> = value["plan"]["tasks"]
            .as_array()
            .unwrap()
            .iter()
            .map(|task| task["path"].as_str().unwrap())
            .collect();
        assert!(paths.contains(&"versions/26.4.1/26.4.1.jar"));
        assert!(paths.contains(&"libraries/org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar"));
        assert!(paths.contains(&"assets/indexes/26.json"));
        assert!(paths.contains(&"assets/objects/a1/a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"));
    }

    #[test]
    fn a_session_tracks_bytes_until_it_is_finished() {
        let plan = install_plan(VERSION, r#"{"arch":"aarch64"}"#, ASSETS);
        let value: serde_json::Value = serde_json::from_str(&plan).unwrap();
        let plan_json = value["plan"].to_string();

        let begin: serde_json::Value = serde_json::from_str(&session_begin(&plan_json)).unwrap();
        assert_eq!(begin["ok"], true);
        let id = begin["session"].as_u64().unwrap();

        let added: serde_json::Value =
            serde_json::from_str(&session_add_bytes(id, "client:26.4.1", 500)).unwrap();
        assert_eq!(added["progress"]["bytesDone"], 500);
        assert_eq!(added["progress"]["bytesTotal"], 2024);
        assert_eq!(added["progress"]["percentBp"], 2470);

        let finished: serde_json::Value =
            serde_json::from_str(&session_finish(id, "client:26.4.1")).unwrap();
        assert_eq!(finished["progress"]["tasksDone"], 1);
        assert_eq!(finished["progress"]["finished"], false);

        session_end(id);
        let gone: serde_json::Value = serde_json::from_str(&session_progress(id)).unwrap();
        assert_eq!(gone["ok"], false);
    }

    #[test]
    fn an_unknown_session_is_an_error_reply() {
        let reply = session_add_bytes(999_999, "x", 1);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], false);
        assert_eq!(value["error"], "unknown install session");
    }

    #[test]
    fn instances_can_be_created_and_listed_through_the_bridge() {
        let mut root = std::env::temp_dir();
        root.push(format!("sindbad-jni-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        let root_str = root.to_string_lossy().to_string();

        let created: serde_json::Value = serde_json::from_str(&instance_create(
            &root_str,
            "لعبة",
            "26.4.1",
            3000,
            "2027-01-01T17:00:00Z",
        ))
        .unwrap();
        assert_eq!(created["ok"], true);
        assert_eq!(created["instance"]["id"], "لعبة");
        assert_eq!(created["instance"]["ramMb"], 1024);

        let listed: serde_json::Value = serde_json::from_str(&instance_list(&root_str)).unwrap();
        assert_eq!(listed["instances"].as_array().unwrap().len(), 1);

        std::fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_launch_plan_bridge_substitutes_the_player() {
        let context = serde_json::json!({
            "playerName": "Moza",
            "uuid": "uuid",
            "accessToken": "token",
            "userType": "msa",
            "gameDir": "/g",
            "assetsDir": "/g/assets",
            "assetIndex": "26",
            "nativesDir": "/g/natives",
            "classpath": ["/g/a.jar"],
            "ramMb": 1024,
            "versionName": "26.4.1",
            "width": 1280,
            "height": 720
        });
        let reply = launch_plan(VERSION, &context.to_string());
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true);
        assert_eq!(value["mainClass"], "net.minecraft.client.main.Main");
        assert_eq!(value["gameArgs"][1], "Moza");
        assert_eq!(value["jvmArgs"][0], "-Xmx1024M");
    }

    #[test]
    fn sizes_are_formatted_in_the_core() {
        assert_eq!(format_size(579_288_000), "552.45 MB");
    }
}
