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
use sindbad_plan::{
    discover_runtimes, installed_runtime, runtime_dir, seal_runtime, InstalledRuntime, LaunchPlan as EnginePlan,
    PlanAccount, PlanInputs, PlanRenderer, RuntimeSpec,
};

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

#[derive(Debug, Serialize)]
struct RuntimeRow {
    id: String,
    #[serde(rename = "javaMajor")]
    java_major: u32,
    #[serde(rename = "javaHome")]
    java_home: String,
    root: String,
    jdk8: bool,
    arch: String,
    #[serde(rename = "installedAt")]
    installed_at: Option<String>,
    source: Option<String>,
    /// Natives for another architecture that a launch never loads. The seal
    /// records them instead of refusing the runtime, so the screen can say so.
    warnings: Vec<String>,
}

fn runtime_row(runtime: &InstalledRuntime) -> RuntimeRow {
    RuntimeRow {
        id: runtime.manifest.id.clone(),
        java_major: runtime.manifest.java_major,
        java_home: runtime.java_home().to_string_lossy().to_string(),
        root: runtime.root.to_string_lossy().to_string(),
        jdk8: runtime.manifest.jdk8,
        arch: runtime.manifest.arch.clone(),
        installed_at: runtime.manifest.installed_at.clone(),
        source: runtime.manifest.source.clone(),
        warnings: runtime.manifest.warnings.clone(),
    }
}

#[derive(Debug, Default, Deserialize)]
struct SealRequest {
    #[serde(default)]
    id: Option<String>,
    #[serde(default)]
    java_major: u32,
    #[serde(default)]
    arch: String,
    #[serde(default)]
    jdk8: bool,
    #[serde(default)]
    pack_sha256: Option<String>,
    #[serde(default)]
    source: Option<String>,
    #[serde(default)]
    installed_at: Option<String>,
}

/// Seal an unpacked runtime: the engine has already streamed and unpacked the
/// packs into `root/<id>/`, and this is the one place that decides the directory
/// now counts as installed.
///
/// The id comes as its own argument because it is the folder name; a spec that
/// carries a different id is a mistake, not something to silently prefer.
pub fn runtime_seal(runtimes_root: &str, id: &str, spec_json: &str) -> String {
    let request: SealRequest = if spec_json.trim().is_empty() {
        SealRequest::default()
    } else {
        match serde_json::from_str(spec_json) {
            Ok(request) => request,
            Err(error) => return error_reply(&format!("invalid runtime spec: {error}")),
        }
    };
    if let Some(named) = request.id.as_deref() {
        if named != id {
            return error_reply(&format!(
                "the spec names runtime '{named}' but the id given is '{id}'"
            ));
        }
    }
    let spec = RuntimeSpec {
        id: id.to_string(),
        java_major: request.java_major,
        arch: request.arch,
        jdk8: request.jdk8,
        pack_sha256: request.pack_sha256,
        source: request.source,
        installed_at: request.installed_at,
    };
    let root = std::path::Path::new(runtimes_root);
    match seal_runtime(root, &spec) {
        Ok(runtime) => serde_json::json!({ "ok": true, "runtime": runtime_row(&runtime) }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

/// Every installed runtime under the root, and where each one's java.home is.
pub fn runtime_list(runtimes_root: &str) -> String {
    let root = std::path::Path::new(runtimes_root);
    let runtimes: Vec<RuntimeRow> = discover_runtimes(root).iter().map(runtime_row).collect();
    serde_json::json!({ "ok": true, "runtimes": runtimes }).to_string()
}

/// One installed runtime by id, or a null runtime when it is not installed.
pub fn runtime_get(runtimes_root: &str, id: &str) -> String {
    let root = std::path::Path::new(runtimes_root);
    if runtime_dir(root, id).is_err() {
        return error_reply(&format!("'{id}' is not a valid runtime id"));
    }
    match installed_runtime(root, id) {
        Some(runtime) => serde_json::json!({ "ok": true, "runtime": runtime_row(&runtime) }).to_string(),
        None => serde_json::json!({ "ok": true, "runtime": serde_json::Value::Null }).to_string(),
    }
}

#[derive(Debug, Deserialize)]
struct PlanRequest {
    #[serde(default = "default_arch")]
    arch: String,
    /// The instance's version folder name, so the client jar lands where the
    /// engine reads it.
    ///
    /// The alias is not a convenience: the app writes `versionDirName` and this struct
    /// reads `version_dir_name`, and serde ignores a key it does not know. That mismatch
    /// put the client jar in `versions/<minecraft version>/` while the classpath asked for
    /// `versions/<instance>/`, and the JVM answered `ClassNotFoundException` for the main
    /// class, which says nothing about a path.
    #[serde(default, alias = "versionDirName")]
    version_dir_name: Option<String>,
    #[serde(default)]
    quick_play: Option<String>,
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
            version_dir_name: None,
            quick_play: None,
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
    let plan = sindbad_download::plan_for_version_in(
        &version,
        &ctx,
        index.as_ref(),
        request.version_dir_name.as_deref(),
    );
    let reply = PlanReply {
        ok: true,
        total_bytes: plan.total_bytes,
        tasks: plan.len(),
        plan,
    };
    serde_json::to_string(&reply).unwrap_or_else(|error| error_reply(&error.to_string()))
}

#[derive(Debug, serde::Deserialize)]
#[serde(rename_all = "camelCase")]
struct LoaderInstallRequest {
    #[serde(default = "default_arch")]
    arch: String,
    instance_root: String,
    loader_id: String,
    loader_version: String,
    base_version_id: String,
    profile_json: String,
    parent_version_json: String,
    #[serde(default)]
    asset_index_json: String,
}

#[derive(Debug, Serialize)]
struct LoaderMergedReply {
    id: String,
    #[serde(rename = "versionDir")]
    version_dir: String,
    #[serde(rename = "mainClass")]
    main_class: String,
    libraries: usize,
}

#[derive(Debug, Serialize)]
struct LoaderInstallReply {
    ok: bool,
    #[serde(rename = "totalBytes")]
    total_bytes: u64,
    tasks: usize,
    plan: sindbad_download::DownloadPlan,
    merged: LoaderMergedReply,
}

/// A refusal with a kind the screen switches on and a sentence only a log reads. The
/// words a person sees are the app's strings, chosen by `kind`: two places owning copy in
/// two languages is one place too many.
fn error_reply_kind(kind: &str, message: &str) -> String {
    serde_json::json!({ "ok": false, "kind": kind, "error": message }).to_string()
}

/// Build the download plan for a mod loader's version.
///
/// The chain is resolved here, at install time, not when the plan is built: a loader
/// profile inherits from the game version it was made for, and the launch plan strips
/// `inheritsFrom` because the engine would otherwise look for a parent it cannot see. The
/// version json that lands on disk keeps `inheritsFrom`, because that is what the loader
/// published and what a later re-merge would need.
pub fn loader_install_plan(request_json: &str) -> String {
    let request: LoaderInstallRequest = match serde_json::from_str(request_json) {
        Ok(request) => request,
        Err(error) => return error_reply_kind("profile_invalid", &format!("invalid request: {error}")),
    };
    let parent = match VersionJson::parse(&request.parent_version_json) {
        Ok(parent) => parent,
        Err(error) => {
            return error_reply_kind(
                "parent_missing",
                &format!("the base version {} did not parse: {error}", request.base_version_id),
            )
        }
    };
    let profile = match VersionJson::parse(&request.profile_json) {
        Ok(profile) => profile,
        Err(error) => {
            return error_reply_kind(
                "profile_invalid",
                &format!(
                    "the {} {} profile did not parse: {error}",
                    request.loader_id, request.loader_version
                ),
            )
        }
    };
    let ctx = RuleContext::android(&request.arch);
    let merged = sindbad_manifest::merge(&parent, &profile);
    let main_class = match merged.main_class.clone().filter(|class| !class.trim().is_empty()) {
        Some(class) => class,
        None => {
            return error_reply_kind(
                "main_class_missing",
                &format!(
                    "the merged {} {} manifest names no main class",
                    request.loader_id, request.loader_version
                ),
            )
        }
    };
    // A library with neither an artifact nor a repository root cannot be downloaded. That
    // is the shape a Forge installer leaves behind, and it is refused here rather than
    // half-downloaded.
    if let Some(missing) = merged.libraries.iter().find(|library| {
        sindbad_manifest::allowed(&library.rules, &ctx)
            && library.downloads.as_ref().and_then(|d| d.artifact.as_ref()).is_none()
            && library.url.is_none()
    }) {
        return error_reply_kind(
            "library_without_artifact",
            &format!("library {} has no artifact and no repository url", missing.name),
        );
    }

    let id = format!(
        "{}-loader-{}-{}",
        request.loader_id, request.loader_version, request.base_version_id
    );
    let version_dir = id.clone();
    let mut stored = profile.clone();
    stored.id = id.clone();
    stored.inherits_from = Some(request.base_version_id.clone());
    let version_path = std::path::Path::new(&request.instance_root)
        .join("versions")
        .join(&version_dir);
    let written = std::fs::create_dir_all(&version_path).and_then(|_| {
        let json = serde_json::to_string(&stored).unwrap_or_default();
        std::fs::write(version_path.join(format!("{version_dir}.json")), json)
    });
    if let Err(error) = written {
        return error_reply_kind(
            "write_failed",
            &format!("could not write {}: {error}", version_path.display()),
        );
    }

    let index = if request.asset_index_json.trim().is_empty() {
        None
    } else {
        match sindbad_manifest::AssetIndexFile::parse(&request.asset_index_json) {
            Ok(index) => Some(index),
            Err(error) => {
                return error_reply_kind(
                    "profile_invalid",
                    &format!("the asset index did not parse: {error}"),
                )
            }
        }
    };
    let plan = sindbad_download::plan_for_version_in(&merged, &ctx, index.as_ref(), Some(&version_dir));
    let reply = LoaderInstallReply {
        ok: true,
        total_bytes: plan.total_bytes,
        tasks: plan.len(),
        plan,
        merged: LoaderMergedReply {
            id,
            version_dir,
            main_class,
            libraries: merged.libraries.len(),
        },
    };
    serde_json::to_string(&reply).unwrap_or_else(|error| error_reply_kind("write_failed", &error.to_string()))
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
    let versions_dir = std::path::Path::new(&context.game_dir).join("versions");
    let version = match resolve_chain(version, &versions_dir) {
        Ok(version) => version,
        Err((kind, message)) => return error_reply_kind(kind, &message),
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

/// One instance's config, for the settings screen.
pub fn instance_get(root: &str, id: &str) -> String {
    let layout = InstanceLayout::new(std::path::Path::new(root).join(id));
    match InstanceConfig::load(&layout) {
        Ok(config) => serde_json::json!({ "ok": true, "instance": config }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

/// Writes an edited config back. The id in the json has to be the id given: a
/// config that renames itself through this call would move files behind the
/// caller's back, and rename has its own function for that.
pub fn instance_save(root: &str, id: &str, config_json: &str) -> String {
    let mut config: InstanceConfig = match serde_json::from_str(config_json) {
        Ok(config) => config,
        Err(error) => return error_reply(&format!("invalid instance config: {error}")),
    };
    if config.id != id {
        return error_reply(&format!(
            "the config names instance '{}' but the id given is '{id}'; use rename for that",
            config.id
        ));
    }
    let layout = InstanceLayout::new(std::path::Path::new(root).join(id));
    // One RAM field, and it is the one -Xmx reads. A save cannot store a value the
    // launch would then clamp to something else.
    config.settings.ram_mb = config.settings.ram_mb.max(256);
    match config.save(&layout) {
        Ok(()) => serde_json::json!({ "ok": true, "instance": config }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

/// The renderers this build knows, with the graphics values each can present.
///
/// A settings screen offers what this returns rather than its own list: the rule
/// about which pairing works is the plan's, and a second copy of it in the UI is
/// how the two drift apart.
pub fn renderers() -> String {
    let rows: Vec<serde_json::Value> = sindbad_plan::RENDERERS
        .iter()
        .map(|spec| {
            serde_json::json!({
                "id": spec.id,
                "name": spec.name,
                "glLibrary": spec.gl_library,
                "eglLibrary": spec.egl_library,
                "graphicsApis": spec.graphics_apis,
            })
        })
        .collect();
    serde_json::json!({ "ok": true, "renderers": rows }).to_string()
}

/// The arguments a person typed into one line, split on whitespace.
fn split_arguments(line: &str) -> Vec<String> {
    line.split_whitespace().map(str::to_string).collect()
}

/// Records a launch of this instance, which is what orders the list.
pub fn instance_mark_played(root: &str, id: &str, now: &str) -> String {
    match sindbad_instance::mark_played(std::path::Path::new(root), id, now) {
        Ok(config) => serde_json::json!({ "ok": true, "instance": config }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

/// Applies the graphics backend setting to one instance's options.txt.
///
/// The setting arrives as the word the settings screen shows. Whether the client
/// jar declares the key comes from the app, because a jar is a zip and this
/// crate does not open zips; the rule about what to write stays here.
pub fn instance_apply_graphics(
    root: &str,
    id: &str,
    setting: &str,
    client_declares_key: bool,
) -> String {
    if !sindbad_instance::is_valid_instance_id(id) {
        return error_reply(&format!("'{id}' is not an instance id"));
    }
    let setting: sindbad_instance::GraphicsApi = match serde_json::from_value(
        serde_json::Value::String(setting.to_string()),
    ) {
        Ok(setting) => setting,
        Err(_) => {
            return error_reply(&format!(
                "'{setting}' is not a graphics setting: use auto, default, opengl, default_opengl or vulkan"
            ))
        }
    };
    let layout = InstanceLayout::new(std::path::Path::new(root).join(id));
    match sindbad_instance::apply_graphics_backend(&layout, setting, client_declares_key) {
        Ok(outcome) => serde_json::json!({
            "ok": true,
            "outcome": outcome.label(),
            "value": outcome.value(),
        })
        .to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

/// Renames an instance: the name, the folder, and the version folder with its
/// json and jar.
pub fn instance_rename(root: &str, id: &str, new_name: &str) -> String {
    match sindbad_instance::rename_instance(std::path::Path::new(root), id, new_name) {
        Ok(config) => serde_json::json!({ "ok": true, "instance": config }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

/// Deletes an instance and everything under it. The only call in the bridge that
/// destroys work, so the id is checked before anything is removed.
pub fn instance_delete(root: &str, id: &str) -> String {
    match sindbad_instance::delete_instance(std::path::Path::new(root), id) {
        Ok(()) => serde_json::json!({ "ok": true }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

pub fn instance_list(root: &str) -> String {
    match sindbad_instance::list_instances(std::path::Path::new(root)) {
        Ok(instances) => serde_json::json!({ "ok": true, "instances": instances }).to_string(),
        Err(error) => error_reply(&error.to_string()),
    }
}

/// The launcher-wide defaults, with the weak-device profile applied once if nothing has
/// ever chosen a value. Every launch reads this, so a 3 GB phone renders at 80% and the
/// plan screen stops claiming a number nobody chose.
pub fn global_defaults(root: &str, total_ram_mb: u64) -> String {
    let defaults = sindbad_instance::GlobalDefaults::load_or_initialise(
        std::path::Path::new(root),
        total_ram_mb,
    );
    serde_json::json!({ "ok": true, "defaults": defaults }).to_string()
}

/// Writes the launcher-wide defaults. A value the person chose goes through here and is
/// then the value every later launch reads.
pub fn global_defaults_save(root: &str, defaults_json: &str) -> String {
    let defaults: sindbad_instance::GlobalDefaults = match serde_json::from_str(defaults_json) {
        Ok(defaults) => defaults,
        Err(error) => return error_reply(&format!("invalid global defaults: {error}")),
    };
    match defaults.save(std::path::Path::new(root)) {
        Ok(()) => serde_json::json!({ "ok": true, "defaults": defaults }).to_string(),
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

    /// The request wire, field by field.
    ///
    /// Serde ignores a key it does not know and fills a missing field with its default,
    /// so a request the app writes in camelCase and a struct that reads snake_case fail
    /// silently: the install writes the client jar to `versions/<minecraft version>/`
    /// while the classpath asks for `versions/<instance>/`, and the JVM answers
    /// `ClassNotFoundException` for the main class. That cost a run. This is the test
    /// that would have caught it in a second, and it covers every field on the wire.
    #[test]
    fn every_field_the_app_sends_reaches_the_request() {
        let request: PlanRequest = serde_json::from_str(
            r#"{"arch":"x86_64","versionDirName":"minecraft-26-4-1"}"#,
        )
        .unwrap();
        assert_eq!(request.arch, "x86_64");
        assert_eq!(request.version_dir_name.as_deref(), Some("minecraft-26-4-1"));

        // The snake_case spelling keeps working, for anything already written that way.
        let snake: PlanRequest =
            serde_json::from_str(r#"{"arch":"arm64-v8a","version_dir_name":"لعبة"}"#).unwrap();
        assert_eq!(snake.version_dir_name.as_deref(), Some("لعبة"));

        // An empty request still answers the defaults rather than failing.
        let empty: PlanRequest = serde_json::from_str("{}").unwrap();
        assert_eq!(empty.arch, default_arch());
        assert_eq!(empty.version_dir_name, None);
    }

    #[test]
    fn the_client_jar_lands_in_the_instance_folder_the_request_names() {
        let reply = install_plan(
            VERSION,
            r#"{"arch":"aarch64","versionDirName":"minecraft-26-4-1"}"#,
            ASSETS,
        );
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true);
        let paths: Vec<&str> = value["plan"]["tasks"]
            .as_array()
            .unwrap()
            .iter()
            .map(|task| task["path"].as_str().unwrap())
            .collect();
        assert!(
            paths.contains(&"versions/minecraft-26-4-1/minecraft-26-4-1.jar"),
            "the client jar has to land where the classpath reads it, got {paths:?}"
        );
        assert!(
            !paths.contains(&"versions/26.4.1/26.4.1.jar"),
            "the folder named after the Minecraft version is the old behaviour: {paths:?}"
        );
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
        // One RAM field, and it is the one -Xmx reads.
        assert_eq!(created["instance"]["settings"]["ram_mb"], 1024);
        assert!(created["instance"].get("ramMb").is_none());

        let listed: serde_json::Value = serde_json::from_str(&instance_list(&root_str)).unwrap();
        assert_eq!(listed["instances"].as_array().unwrap().len(), 1);

        std::fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_ram_a_person_chose_is_the_ram_the_plan_uses() {
        // RAM is stored once, in `settings.ram_mb`, and that is the number the plan
        // reads. There used to be a second copy at the top level for the card; two
        // fields that must agree is a bug waiting for the day someone writes one.
        let mut root = std::env::temp_dir();
        root.push(format!("sindbad-jni-ram-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        let root_str = root.to_string_lossy().to_string();

        let created: serde_json::Value = serde_json::from_str(&instance_create(
            &root_str,
            "رام",
            "26.4.1",
            8192,
            "2027-01-01T17:00:00Z",
        ))
        .unwrap();
        let id = created["instance"]["id"].as_str().unwrap().to_string();
        assert_ne!(created["instance"]["settings"]["ram_mb"], 4096);

        let fetched: serde_json::Value =
            serde_json::from_str(&instance_get(&root_str, &id)).unwrap();
        let mut config = fetched["instance"].clone();
        config["settings"]["ram_mb"] = serde_json::json!(4096);
        let saved: serde_json::Value =
            serde_json::from_str(&instance_save(&root_str, &id, &config.to_string())).unwrap();
        assert_eq!(saved["ok"], true);

        let instance_root = format!("{root_str}/{id}");
        let target: serde_json::Value =
            serde_json::from_str(&launch_target(&instance_root, "release", 100)).unwrap();
        assert_eq!(target["target"]["settings"]["ram_mb"], 4096);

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
    fn the_renderer_list_comes_from_the_plan_with_its_graphics_values() {
        let reply: serde_json::Value = serde_json::from_str(&renderers()).unwrap();
        assert_eq!(reply["ok"], true);
        let rows = reply["renderers"].as_array().unwrap();
        let ltw = rows.iter().find(|row| row["id"] == "ltw").unwrap();
        assert_eq!(ltw["name"], "LTW");
        let apis: Vec<&str> = ltw["graphicsApis"]
            .as_array()
            .unwrap()
            .iter()
            .map(|value| value.as_str().unwrap())
            .collect();
        assert!(apis.contains(&"opengl"));
        assert!(!apis.contains(&"vulkan"), "ltw cannot present vulkan");
    }

    #[test]
    fn a_renderer_id_is_refused_where_a_graphics_setting_belongs() {
        let mut root = std::env::temp_dir();
        root.push(format!("sindbad-jni-graphics-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        let root_str = root.to_string_lossy().to_string();
        let created: serde_json::Value = serde_json::from_str(&instance_create(
            &root_str,
            "جرافيك",
            "26.4.1",
            6144,
            "2027-01-01T17:00:00Z",
        ))
        .unwrap();
        let id = created["instance"]["id"].as_str().unwrap().to_string();

        let refused: serde_json::Value =
            serde_json::from_str(&instance_apply_graphics(&root_str, &id, "ltw", true)).unwrap();
        assert_eq!(refused["ok"], false);

        let written: serde_json::Value =
            serde_json::from_str(&instance_apply_graphics(&root_str, &id, "vulkan", true)).unwrap();
        assert_eq!(written["ok"], true);
        assert_eq!(written["outcome"], "written");
        assert_eq!(written["value"], "vulkan");

        let options = std::fs::read_to_string(format!("{root_str}/{id}/minecraft/options.txt"))
            .unwrap();
        assert!(options.contains("preferredGraphicsBackend:\"vulkan\""));

        std::fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn sizes_are_formatted_in_the_core() {
        assert_eq!(format_size(579_288_000), "552.45 MB");
    }
}

/// The launch face of an instance on disk, as JSON. `version_type` is
/// `release` / `snapshot` / `old` / `unknown`.
pub fn launch_target(instance_root: &str, version_type: &str, global_ratio: u32) -> String {
    let root = std::path::Path::new(instance_root);
    let config = match sindbad_instance::InstanceConfig::load(&sindbad_instance::InstanceLayout::new(root)) {
        Ok(config) => config,
        Err(error) => return error_reply(&error.to_string()),
    };
    let kind = match version_type {
        "release" => sindbad_instance::VersionType::Release,
        "snapshot" => sindbad_instance::VersionType::Snapshot,
        "old" => sindbad_instance::VersionType::Old,
        _ => sindbad_instance::VersionType::Unknown,
    };
    let layout = sindbad_instance::InstanceLayout::new(root);
    let target = config.launch_target(&layout, kind, global_ratio);
    serde_json::json!({ "ok": true, "target": target }).to_string()
}

/// What the platform supplies to plan assembly, from JSON.
// deny_unknown_fields, now that a test pins the key set the app actually sends against this
// struct: a key the app writes and this does not declare is a mismatch between two sides of one
// commit, and refusing it loudly is the whole point of the exercise that found `quickPlay`.
#[derive(Debug, serde::Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct PlanInputsJson {
    launch_id: String,
    runtimes_root: String,
    device_total_ram_mb: u64,
    screen_width: u32,
    screen_height: u32,
    global_resolution_ratio: u32,
    /// The instance's resolved render ratio, custom box included. Absent means the
    /// caller has no instance value and the target's own setting is used.
    /// The runtime the instance names, when it names one.
    #[serde(default)]
    java_runtime_override: Option<String>,
    /// Where the app's libraries live, for the renderer's EGL and GL paths.
    #[serde(default)]
    native_library_dir: String,
    /// The address quick play joins, from the instance config. One launch only.
    #[serde(default)]
    quick_play: Option<String>,
    /// The app's cache directory: TMPDIR. Android has no /tmp.
    #[serde(default)]
    tmp_dir: Option<String>,
    /// The app's files directory: HOME.
    #[serde(default)]
    home_dir: Option<String>,
    #[serde(default)]
    resolution_ratio: Option<u32>,
    #[serde(default)]
    custom_width: Option<u32>,
    #[serde(default)]
    custom_height: Option<u32>,
    assets_dir: String,
    natives_dir: String,
    lwjgl_natives_dir: String,
    lwjgl_version: String,
    resolv_conf: String,
    #[serde(default)]
    classpath: Vec<String>,
    #[serde(default)]
    arch_hint: String,
    renderer_id: String,
    #[serde(default)]
    renderer_plugin_path: Option<String>,
    #[serde(default)]
    renderer_egl_library: Option<String>,
    #[serde(default)]
    renderer_gl_library: Option<String>,
    #[serde(default)]
    renderer_driver: Option<String>,
    account_username: String,
    account_uuid: String,
    /// The session's access token. Empty when the launch is offline; the app decides
    /// that, this side only carries it.
    #[serde(default)]
    account_access_token: String,
    account_token_substituted: bool,
    args: Vec<String>,
    env: std::collections::BTreeMap<String, String>,
    runtime_bound_env: Vec<String>,
    engine_libraries: Vec<String>,
    cwd: String,
    log_path: String,
    marker_dir: String,
    launch_record_path: String,
    #[serde(default)]
    jna_library_path: Option<String>,
    offline_account_login: bool,
    enable_touch_proxy: bool,
    fpe_emulator_mod_detected: bool,
    use_local_language: bool,
    has_vulkan_backend: bool,
}

/// Assemble the engine's launch plan and validate it before it leaves Rust.
///
/// A refusal is a reply, not a panic: the caller shows the reason, which is how a
/// missing runtime or a broken manifest reaches the user instead of a dead launch.
/// Follow `inheritsFrom` to the parent's installed version and merge, so the plan always
/// carries the finished manifest.
///
/// The stored version json keeps its chain for a person to read; the engine cannot resolve
/// a parent, so the plan must not carry one. Without this, an instance repointed at a loader
/// version would launch a profile with none of the base version's libraries: a working launch
/// turned into a broken one by a single field.
///
/// Bounded at eight links, because a chain that loops would otherwise hang a launch, and
/// refused by name when a parent is missing, because that is a person who deleted something.
fn resolve_chain(version: VersionJson, versions_dir: &std::path::Path) -> Result<VersionJson, (&'static str, String)> {
    let mut current = version;
    let mut depth = 0;
    while let Some(parent_id) = current.inherits_from.clone() {
        depth += 1;
        if depth > 8 {
            return Err((
                "parent_missing",
                format!("the inheritsFrom chain from {} is deeper than eight links", current.id),
            ));
        }
        let path = versions_dir.join(&parent_id).join(format!("{parent_id}.json"));
        let text = std::fs::read_to_string(&path).map_err(|error| {
            (
                "parent_missing",
                format!("the parent version {parent_id} is not installed at {}: {error}", path.display()),
            )
        })?;
        let parent = VersionJson::parse(&text).map_err(|error| {
            (
                "parent_invalid",
                format!("the parent version {parent_id} did not parse: {error}"),
            )
        })?;
        // merge() clears the chain on its result, so carry the parent's own link forward:
        // a loader profile's parent may itself inherit from something.
        let grandparent = parent.inherits_from.clone();
        current = sindbad_manifest::merge(&parent, &current);
        current.inherits_from = grandparent;
    }
    Ok(current)
}

pub fn plan_for_device(target_json: &str, inputs_json: &str, version_json: &str) -> String {
    let target: sindbad_instance::LaunchTarget = match serde_json::from_str(target_json) {
        Ok(target) => target,
        Err(error) => return error_reply(&format!("invalid launch target: {error}")),
    };
    let version = match sindbad_manifest::VersionJson::parse(version_json) {
        Ok(version) => version,
        Err(error) => return error_reply(&error.to_string()),
    };
    // The chain is resolved against the instance's own versions folder, so a version that
    // inherits from a parent is planned as the finished thing and the engine never sees a
    // parent it cannot look up.
    let versions_dir = std::path::Path::new(&target.game_home).join("versions");
    let version = match resolve_chain(version, &versions_dir) {
        Ok(version) => version,
        Err((kind, message)) => return error_reply_kind(kind, &message),
    };
    let inputs: PlanInputsJson = match serde_json::from_str(inputs_json) {
        Ok(inputs) => inputs,
        Err(error) => return error_reply(&format!("invalid plan inputs: {error}")),
    };

    let arch_hint = if inputs.arch_hint.is_empty() {
        "aarch64".to_string()
    } else {
        inputs.arch_hint.clone()
    };
    let mut classpath = inputs.classpath;
    let mut args = inputs.args;
    if classpath.is_empty() {
        classpath = sindbad_plan::classpath_for(
            &version,
            &target.game_home,
            &target.version_dir_name,
            &arch_hint,
        );
    }
    let plan_inputs = PlanInputs {
        launch_id: inputs.launch_id,
        runtimes_root: std::path::PathBuf::from(inputs.runtimes_root),
        device_total_ram_mb: inputs.device_total_ram_mb,
        screen_width: inputs.screen_width,
        screen_height: inputs.screen_height,
        global_resolution_ratio: inputs.global_resolution_ratio,
        java_runtime_override: inputs.java_runtime_override,
        quick_play: inputs.quick_play.clone(),
        native_library_dir: inputs.native_library_dir,
        tmp_dir: inputs.tmp_dir,
        home_dir: inputs.home_dir,
        resolution_ratio: inputs.resolution_ratio,
        custom_width: inputs.custom_width,
        custom_height: inputs.custom_height,
        assets_dir: inputs.assets_dir,
        natives_dir: inputs.natives_dir,
        lwjgl_natives_dir: inputs.lwjgl_natives_dir,
        lwjgl_version: inputs.lwjgl_version,
        resolv_conf: inputs.resolv_conf,
        classpath,
        renderer: PlanRenderer {
            id: inputs.renderer_id,
            plugin_path: inputs.renderer_plugin_path,
            egl_library: inputs.renderer_egl_library,
            gl_library: inputs.renderer_gl_library,
            driver: inputs.renderer_driver,
        },
        account: PlanAccount {
            username: inputs.account_username,
            uuid: inputs.account_uuid,
            access_token: inputs.account_access_token,
            token_substituted: inputs.account_token_substituted,
        },
        args: args.clone(),
        env: inputs.env,
        runtime_bound_env: inputs.runtime_bound_env,
        engine_libraries: inputs.engine_libraries,
        cwd: inputs.cwd,
        log_path: inputs.log_path,
        marker_dir: inputs.marker_dir,
        launch_record_path: inputs.launch_record_path,
        jna_library_path: inputs.jna_library_path,
        offline_account_login: inputs.offline_account_login,
        enable_touch_proxy: inputs.enable_touch_proxy,
        fpe_emulator_mod_detected: inputs.fpe_emulator_mod_detected,
        use_local_language: inputs.use_local_language,
        has_vulkan_backend: inputs.has_vulkan_backend,
    };

    // A preview carries no argument array of its own: Rust builds it from the
    // version and the target, so the screen shows the real command line rather
    // than one Kotlin assembled by hand.
    let mut plan_inputs = plan_inputs;
    if plan_inputs.args.is_empty() {
        let index_name = version
            .asset_index
            .as_ref()
            .map(|index| index.id.clone())
            .or_else(|| version.assets.clone())
            .unwrap_or_default();
        let launch_ctx = LaunchContext {
            player_name: plan_inputs.account.username.clone(),
            uuid: plan_inputs.account.uuid.clone(),
            // Offline launches have no token and Minecraft still wants the argument,
            // so they carry the dummy "0" that has always meant "nobody": that is not a
            // lie, it is the offline convention. A signed-in launch carries the real
            // token, and the plan refuses to pretend otherwise.
            access_token: if plan_inputs.account.access_token.is_empty() {
                "0".to_string()
            } else {
                plan_inputs.account.access_token.clone()
            },
            user_type: "legacy".to_string(),
            game_dir: target.game_home.clone(),
            assets_dir: plan_inputs.assets_dir.clone(),
            asset_index: index_name,
            natives_dir: plan_inputs.natives_dir.clone(),
            classpath: plan_inputs.classpath.clone(),
            ram_mb: target.settings.clamped_ram_mb(),
            launcher_name: "Sindbad".to_string(),
            launcher_version: "0.1.0".to_string(),
            version_name: version.id.clone(),
            version_type: target.version_type.label().to_string(),
            width: plan_inputs.screen_width,
            height: plan_inputs.screen_height,
            clientid: String::new(),
            xuid: String::new(),
            // Quick play comes from the instance config, which the app clears at the
            // handover so it lasts exactly one launch.
            quick_play: plan_inputs.quick_play.clone(),
            // The instance's own arguments reach the JVM and the game here. They
            // are stored as one line each, which is how a person types them, and
            // split on whitespace: a quoted argument with a space in it is not
            // supported yet, and splitting it silently would be worse than the
            // limitation being visible in this comment.
            extra_jvm_args: split_arguments(&target.settings.jvm_args),
            extra_game_args: split_arguments(&target.settings.game_args),
        };
        let rule_ctx = sindbad_manifest::rules::RuleContext::android(&arch_hint);
        match sindbad_launch::build(&version, &launch_ctx, &rule_ctx) {
            Ok(launch) => plan_inputs.args = launch.argv(),
            Err(error) => return error_reply(&error.to_string()),
        }
    }

    let plan: EnginePlan = match sindbad_plan::build_plan(&target, &version, &plan_inputs) {
        Ok(plan) => plan,
        Err(error) => return error_reply(&error.to_string()),
    };
    let plan_json = match serde_json::to_string(&plan) {
        Ok(json) => json,
        Err(error) => return error_reply(&error.to_string()),
    };
    match sindbad_plan::validate_plan_json(&plan_json) {
        Ok(()) => serde_json::json!({ "ok": true, "plan": plan, "valid": true }).to_string(),
        Err(reason) => error_reply(&format!("the plan failed its own validation: {reason}")),
    }
}

#[cfg(test)]
mod plan_bridge_tests {
    use super::*;
    use std::fs;

    fn temp_dir(name: &str) -> std::path::PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-jni-plan-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&path);
        fs::create_dir_all(&path).unwrap();
        path
    }

    #[test]
    fn a_target_comes_from_the_instance_on_disk() {
        let root = temp_dir("target");
        let config = sindbad_instance::InstanceConfig::create("لعبة", "26.4.1", 3000, "")
            .unwrap();
        let layout = sindbad_instance::InstanceLayout::new(root.join(&config.id));
        config.save(&layout).unwrap();

        let reply = launch_target(&layout.root().to_string_lossy(), "release", 100);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true);
        assert_eq!(value["target"]["version_dir_name"], "لعبة");
        assert_eq!(value["target"]["version_type"], "release");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_missing_runtime_is_a_named_refusal_not_a_panic() {
        let root = temp_dir("noruntime");
        let config = sindbad_instance::InstanceConfig::create("x", "26.4.1", 3000, "").unwrap();
        let layout = sindbad_instance::InstanceLayout::new(root.join(&config.id));
        config.save(&layout).unwrap();
        let target = launch_target(&layout.root().to_string_lossy(), "release", 100);
        let target_json = serde_json::from_str::<serde_json::Value>(&target).unwrap()["target"].to_string();

        let inputs = serde_json::json!({
            "launchId": "l1",
            "runtimesRoot": root.join("runtimes").to_string_lossy(),
            "deviceTotalRamMb": 3000,
            "screenWidth": 2400,
            "screenHeight": 1080,
            "globalResolutionRatio": 100,
            "assetsDir": "/a",
            "nativesDir": "/n",
            "lwjglNativesDir": "/l",
            "lwjglVersion": "3.4.3",
            "resolvConf": "/r",
            "classpath": ["/a.jar"],
            "rendererId": "egl",
            "accountUsername": "Moza",
            "accountUuid": "uuid",
            "accountTokenSubstituted": true,
            "args": ["/java"],
            "env": {},
            "runtimeBoundEnv": [],
            "engineLibraries": ["/libopenal.so"],
            "cwd": "/c",
            "logPath": "/l.log",
            "markerDir": "/m",
            "launchRecordPath": "/rec.json",
            "offlineAccountLogin": false,
            "enableTouchProxy": true,
            "fpeEmulatorModDetected": false,
            "useLocalLanguage": true,
            "hasVulkanBackend": false
        })
        .to_string();

        let version = r#"{"id":"26.4.1","mainClass":"net.minecraft.client.main.Main","javaVersion":{"majorVersion":21}}"#;
        let reply = plan_for_device(&target_json, &inputs, version);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], false);
        assert!(value["error"].as_str().unwrap().contains("no Java 21 runtime"));
        fs::remove_dir_all(&root).unwrap();
    }

    /// Quick play has to reach the plan's argument array, not only the launch builder.
    ///
    /// The server list's Play button writes the address into the instance; the plan is what
    /// the engine executes. A value that stops at the launch context is a flag nobody sees.
    /// The app's own key set, parsed against the struct that receives it.
    ///
    /// Every key here is one `LaunchPlanner.inputs()` writes. With `deny_unknown_fields` on,
    /// this is the test that turns "I think the two sides agree" into a fact: an undeclared
    /// key fails here rather than being ignored at launch, which is how `quickPlay` was lost.
    #[test]
    fn every_key_the_app_sends_is_one_this_struct_declares() {
        let json = r#"{
            "launchId": "preview-1",
            "runtimesRoot": "/files/runtimes",
            "deviceTotalRamMb": 3000,
            "screenWidth": 2400,
            "screenHeight": 1080,
            "globalResolutionRatio": 100,
            "javaRuntimeOverride": "jre21",
            "nativeLibraryDir": "/data/app/lib/x86_64",
            "quickPlay": "play.example.net:25565",
            "tmpDir": "/data/cache",
            "homeDir": "/data/files",
            "resolutionRatio": 80,
            "customWidth": 1920,
            "customHeight": 1080,
            "assetsDir": "/i/minecraft/assets",
            "nativesDir": "/i/minecraft/natives",
            "lwjglNativesDir": "/i/minecraft/lwjgl",
            "lwjglVersion": "3.4.3",
            "resolvConf": "/i/minecraft/resolv.conf",
            "classpath": ["/a.jar"],
            "archHint": "aarch64",
            "rendererId": "ltw",
            "accountUsername": "Moza",
            "accountUuid": "uuid",
            "accountAccessToken": "0",
            "accountTokenSubstituted": true,
            "args": [],
            "env": {},
            "runtimeBoundEnv": ["DALVIK_JAVAVM"],
            "engineLibraries": ["/libopenal.so"],
            "cwd": "/i/minecraft",
            "logPath": "/i/logs/latest.log",
            "markerDir": "/data/cache/launch-markers",
            "launchRecordPath": "/data/files/attempt.json",
            "offlineAccountLogin": false,
            "enableTouchProxy": true,
            "fpeEmulatorModDetected": false,
            "useLocalLanguage": true,
            "hasVulkanBackend": false
        }"#;
        let parsed: PlanInputsJson = serde_json::from_str(json)
            .unwrap_or_else(|error| panic!("the app's key set does not match this struct: {error}"));
        assert_eq!(parsed.quick_play.as_deref(), Some("play.example.net:25565"));
        assert!(format!("{:?}", parsed.renderer_id).contains("ltw"));
    }

    #[test]
    fn quick_play_reaches_the_plans_arguments() {
        let root = temp_dir("quickplay");
        let config = sindbad_instance::InstanceConfig::create("x", "26.4.1", 3000, "").unwrap();
        let layout = sindbad_instance::InstanceLayout::new(root.join(&config.id));
        config.save(&layout).unwrap();
        let target = launch_target(&layout.root().to_string_lossy(), "release", 100);
        let target_json = serde_json::from_str::<serde_json::Value>(&target).unwrap()["target"].to_string();

        let runtime_dir = root.join("runtimes/jre21");
        fs::create_dir_all(runtime_dir.join("lib/aarch64")).unwrap();
        fs::write(
            runtime_dir.join("runtime.json"),
            r#"{"id":"jre21","java_major":21,"arch":"aarch64","jdk8":false}"#,
        )
        .unwrap();

        let inputs = serde_json::json!({
            "launchId": "l1",
            "runtimesRoot": root.join("runtimes").to_string_lossy(),
            "deviceTotalRamMb": 3000,
            "screenWidth": 2400,
            "screenHeight": 1080,
            "globalResolutionRatio": 100,
            "assetsDir": "/a",
            "nativesDir": "/n",
            "lwjglNativesDir": "/l",
            "lwjglVersion": "3.4.3",
            "resolvConf": "/r",
            "classpath": ["/a.jar"],
            "rendererId": "egl",
            "accountUsername": "Moza",
            "accountUuid": "uuid",
            "accountTokenSubstituted": true,
            "args": [],
            "env": {},
            "runtimeBoundEnv": [],
            "engineLibraries": ["/libopenal.so"],
            "cwd": "/c",
            "logPath": "/l.log",
            "markerDir": "/m",
            "launchRecordPath": "/rec.json",
            "quickPlay": "play.example.net:25566",
            "offlineAccountLogin": false,
            "enableTouchProxy": true,
            "fpeEmulatorModDetected": false,
            "useLocalLanguage": true,
            "hasVulkanBackend": false
        })
        .to_string();

        // The version declares quick play multiplayer, so the modern flag is the one expected.
        let version = r#"{"id":"26.4.1","mainClass":"net.minecraft.client.main.Main","javaVersion":{"majorVersion":21},"quickPlay":{"isQuickPlayMultiplayer":true,"isQuickPlaySingleplayer":false},"arguments":{"jvm":["-cp","${classpath}"],"game":["--username","${auth_player_name}","--gameDir","${game_directory}"]}}"#;
        let reply = plan_for_device(&target_json, &inputs, version);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true, "{reply}");
        let args: Vec<String> = value["plan"]["exec"]["args"]
            .as_array()
            .expect("exec.args")
            .iter()
            .map(|arg| arg.as_str().unwrap_or_default().to_string())
            .collect();
        assert!(
            args.contains(&"--quickPlayMultiplayer".to_string()),
            "the flag is not in the plan: {args:?}"
        );
        assert!(
            args.contains(&"play.example.net:25566".to_string()),
            "the address is not in the plan: {args:?}"
        );
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_plan_for_an_installed_runtime_is_valid_and_carries_the_runtime_name() {
        let root = temp_dir("withruntime");
        let config = sindbad_instance::InstanceConfig::create("x", "26.4.1", 3000, "").unwrap();
        let layout = sindbad_instance::InstanceLayout::new(root.join(&config.id));
        config.save(&layout).unwrap();
        let target = launch_target(&layout.root().to_string_lossy(), "release", 100);
        let target_json = serde_json::from_str::<serde_json::Value>(&target).unwrap()["target"].to_string();

        let runtime_dir = root.join("runtimes/jre21");
        fs::create_dir_all(runtime_dir.join("lib/aarch64")).unwrap();
        fs::write(
            runtime_dir.join("runtime.json"),
            r#"{"id":"jre21","java_major":21,"arch":"aarch64","jdk8":false}"#,
        )
        .unwrap();

        let inputs = serde_json::json!({
            "launchId": "l1",
            "runtimesRoot": root.join("runtimes").to_string_lossy(),
            "deviceTotalRamMb": 3000,
            "screenWidth": 2400,
            "screenHeight": 1080,
            "globalResolutionRatio": 100,
            "assetsDir": "/a",
            "nativesDir": "/n",
            "lwjglNativesDir": "/l",
            "lwjglVersion": "3.4.3",
            "resolvConf": "/r",
            "classpath": ["/a.jar"],
            "rendererId": "egl",
            "accountUsername": "Moza",
            "accountUuid": "uuid",
            "accountTokenSubstituted": true,
            "args": ["/java"],
            "env": {},
            "runtimeBoundEnv": [],
            "engineLibraries": ["/libopenal.so"],
            "cwd": "/c",
            "logPath": "/l.log",
            "markerDir": "/m",
            "launchRecordPath": "/rec.json",
            "offlineAccountLogin": false,
            "enableTouchProxy": true,
            "fpeEmulatorModDetected": false,
            "useLocalLanguage": true,
            "hasVulkanBackend": false
        })
        .to_string();

        let version = r#"{"id":"26.4.1","mainClass":"net.minecraft.client.main.Main","javaVersion":{"majorVersion":21}}"#;
        let reply = plan_for_device(&target_json, &inputs, version);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true, "{reply}");
        assert_eq!(value["plan"]["java"]["runtime_name"], "jre21");
        assert_eq!(value["plan"]["java"]["dlopen_libraries"].as_array().unwrap().len(), 10);
        assert_eq!(value["plan"]["derived"]["render_width"], 1920);
        assert_eq!(value["valid"], true);
        fs::remove_dir_all(&root).unwrap();
    }
}

mod runtime_bridge_tests {
    use super::*;
    use std::fs;

    const PARENT_VERSION: &str = r#"{"id":"26.4.1","type":"release","mainClass":"net.minecraft.client.main.Main","assetIndex":{"id":"26","url":"https://example.invalid/26.json","sha1":"aa","size":12},"downloads":{"client":{"url":"https://example.invalid/client.jar","sha1":"bb","size":1000}},"libraries":[{"name":"org.lwjgl:lwjgl:3.3.3","downloads":{"artifact":{"path":"org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar","url":"https://example.invalid/lwjgl.jar","sha1":"cc","size":500}}}]}"#;
    const PARENT_ASSETS: &str = r#"{"objects":{"icons/icon_16x16.png":{"hash":"a1b2c3d4e5f60718293a4b5c6d7e8f9012345678","size":512}}}"#;

    const FABRIC_PROFILE: &str = r#"{
      "id": "fabric-loader-0.16.5-26.4.1",
      "inheritsFrom": "26.4.1",
      "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
      "libraries": [
        {"name": "net.fabricmc:fabric-loader:0.16.5", "downloads": {"artifact": {"path": "net/fabricmc/fabric-loader/0.16.5/fabric-loader-0.16.5.jar", "url": "https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.16.5/fabric-loader-0.16.5.jar", "sha1": "dd", "size": 100}}}
      ]
    }"#;

    #[test]
    fn a_loader_install_resolves_the_chain_and_writes_the_version() {
        let root = temp_dir("loaderinstall");
        let instance = root.join("inst");
        let request = serde_json::json!({
            "arch": "aarch64",
            "instanceRoot": instance.to_string_lossy(),
            "loaderId": "fabric",
            "loaderVersion": "0.16.5",
            "baseVersionId": "26.4.1",
            "profileJson": FABRIC_PROFILE,
            "parentVersionJson": PARENT_VERSION,
            "assetIndexJson": PARENT_ASSETS
        })
        .to_string();
        let reply = loader_install_plan(&request);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true, "{reply}");
        assert_eq!(value["merged"]["id"], "fabric-loader-0.16.5-26.4.1");
        assert_eq!(
            value["merged"]["mainClass"],
            "net.fabricmc.loader.impl.launch.knot.KnotClient"
        );
        // the parent's client jar and the loader's library are both in the plan
        assert!(value["tasks"].as_u64().unwrap() >= 2, "{reply}");
        assert!(value["totalBytes"].as_u64().unwrap() > 0, "{reply}");

        // The stored version keeps the chain: it is what the loader published.
        let stored = instance.join("versions/fabric-loader-0.16.5-26.4.1/fabric-loader-0.16.5-26.4.1.json");
        let written: serde_json::Value = serde_json::from_str(&fs::read_to_string(&stored).unwrap()).unwrap();
        assert_eq!(written["inheritsFrom"], "26.4.1");
        assert_eq!(written["id"], "fabric-loader-0.16.5-26.4.1");
        fs::remove_dir_all(&root).unwrap();
    }

    /// The join the app depends on: what the install writes is what the launch reads.
    ///
    /// The install names the folder (`versionDir`), writes `versions/<dir>/<dir>.json`,
    /// and hands the app that name to put in the instance config; the launch then reads
    /// `versions/<config.versionDirName>/<config.versionDirName>.json`. Nothing in either
    /// half checks the other, so a disagreement is a launch that refuses with "not
    /// installed" for a version that is installed. This test walks the whole path with a
    /// profile shaped the way Fabric publishes one.
    #[test]
    fn the_folder_the_install_writes_is_the_folder_the_launch_reads() {
        let root = temp_dir("loaderjoin");
        let instance = root.join("inst");
        let request = serde_json::json!({
            "arch": "aarch64",
            "instanceRoot": instance.to_string_lossy(),
            "loaderId": "fabric",
            "loaderVersion": "0.16.5",
            "baseVersionId": "26.4.1",
            "profileJson": FABRIC_PROFILE,
            "parentVersionJson": PARENT_VERSION,
            "assetIndexJson": PARENT_ASSETS
        })
        .to_string();
        let reply: serde_json::Value = serde_json::from_str(&loader_install_plan(&request)).unwrap();
        assert_eq!(reply["ok"], true, "{reply}");

        // 1. The name the app puts in the instance config.
        let version_dir = reply["merged"]["versionDir"].as_str().expect("merged.versionDir");
        assert_eq!(version_dir, reply["merged"]["id"].as_str().unwrap());

        // 2. The file the launch plan reads, derived exactly as the app derives it.
        let launch_reads = instance
            .join("versions")
            .join(version_dir)
            .join(format!("{version_dir}.json"));
        assert!(
            launch_reads.is_file(),
            "the launch would refuse: {} does not exist",
            launch_reads.display()
        );

        // 3. Everything the plan downloads lands inside that same folder, so a launch
        //    that finds the json also finds the loader jar the json names.
        let plan = &reply["plan"];
        let tasks = plan["tasks"].as_array().expect("plan.tasks");
        let loader_jar = tasks
            .iter()
            .find(|task| task["path"].as_str().is_some_and(|path| path.contains("fabric-loader")))
            .unwrap_or_else(|| panic!("the loader jar is not in the plan: {reply}"));
        let path = loader_jar["path"].as_str().unwrap();
        assert!(
            path.starts_with(&format!("versions/{version_dir}/")),
            "the loader jar is planned outside the version folder: {path}"
        );
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_version_that_inherits_is_planned_as_the_merged_thing() {
        let root = temp_dir("chainmerge");
        let versions = root.join("versions");
        fs::create_dir_all(versions.join("26.4.1")).unwrap();
        fs::write(versions.join("26.4.1/26.4.1.json"), PARENT_VERSION).unwrap();
        let child = serde_json::json!({
            "id": "fabric-loader-0.20.1-26.4.1",
            "inheritsFrom": "26.4.1",
            "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
            "libraries": [{"name": "net.fabricmc:fabric-loader:0.20.1", "downloads": {"artifact": {"path": "net/fabricmc/fabric-loader/0.20.1/fabric-loader-0.20.1.jar", "url": "https://maven.fabricmc.net/fabric-loader-0.20.1.jar", "sha1": "dd", "size": 100}}}]
        })
        .to_string();

        let merged = resolve_chain(VersionJson::parse(&child).unwrap(), &versions).unwrap();
        // the parent's client jar and the loader's library, and no chain left behind
        assert_eq!(merged.libraries.len(), 2, "{:?}", merged.libraries.iter().map(|l| &l.name).collect::<Vec<_>>());
        assert!(merged.inherits_from.is_none());
        assert_eq!(
            merged.main_class.as_deref(),
            Some("net.fabricmc.loader.impl.launch.knot.KnotClient")
        );
        // the parent's client download survives the merge, which is what a launch needs
        assert!(merged.downloads.as_ref().and_then(|d| d.client.as_ref()).is_some());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn what_an_install_writes_is_what_a_launch_can_resolve() {
        // The seam Main asked about: the install writes a version json that keeps its
        // chain, and the launch plan has to resolve that chain from disk. This test walks
        // the whole path, so a change on either side of it fails here.
        let root = temp_dir("installthenlaunch");
        let instance = root.join("inst");
        let versions = instance.join("versions");
        fs::create_dir_all(versions.join("26.4.1")).unwrap();
        fs::write(versions.join("26.4.1/26.4.1.json"), PARENT_VERSION).unwrap();

        let request = serde_json::json!({
            "arch": "aarch64",
            "instanceRoot": instance.to_string_lossy(),
            "loaderId": "fabric",
            "loaderVersion": "0.16.5",
            "baseVersionId": "26.4.1",
            "profileJson": FABRIC_PROFILE,
            "parentVersionJson": PARENT_VERSION,
            "assetIndexJson": PARENT_ASSETS
        })
        .to_string();
        let reply: serde_json::Value = serde_json::from_str(&loader_install_plan(&request)).unwrap();
        assert_eq!(reply["ok"], true, "{reply}");
        let version_dir = reply["merged"]["versionDir"].as_str().unwrap().to_string();

        // The stored file keeps the chain, which is what a person reads and what the plan
        // resolves. Then the resolve must produce the parent's library plus the loader's.
        let stored = fs::read_to_string(versions.join(&version_dir).join(format!("{version_dir}.json"))).unwrap();
        let child = VersionJson::parse(&stored).unwrap();
        assert_eq!(child.inherits_from.as_deref(), Some("26.4.1"));
        let merged = resolve_chain(child, &versions).unwrap();
        assert_eq!(merged.libraries.len(), 2, "{:?}", merged.libraries.iter().map(|l| &l.name).collect::<Vec<_>>());
        assert!(merged.inherits_from.is_none());
        assert!(merged.downloads.as_ref().and_then(|d| d.client.as_ref()).is_some());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_missing_parent_is_refused_by_name() {
        let root = temp_dir("chainmissing");
        let versions = root.join("versions");
        fs::create_dir_all(&versions).unwrap();
        let child = r#"{"id":"x","inheritsFrom":"26.4.1","mainClass":"a.B"}"#;
        let error = resolve_chain(VersionJson::parse(child).unwrap(), &versions).unwrap_err();
        assert_eq!(error.0, "parent_missing");
        assert!(error.1.contains("26.4.1"), "{}", error.1);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn a_profile_with_no_main_class_is_refused_by_kind() {
        let root = temp_dir("loadernomain");
        let request = serde_json::json!({
            "arch": "aarch64",
            "instanceRoot": root.join("inst").to_string_lossy(),
            "loaderId": "quilt",
            "loaderVersion": "0.1",
            "baseVersionId": "26.4.1",
            "profileJson": r#"{"id":"x","inheritsFrom":"26.4.1","libraries":[]}"#,
            // neither the profile nor the parent names a main class, which is the only
            // way this failure happens: a child with none inherits the parent's
            "parentVersionJson": r#"{"id":"26.4.1","libraries":[]}"#,
            "assetIndexJson": ""
        })
        .to_string();
        let reply = loader_install_plan(&request);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], false, "{reply}");
        assert_eq!(value["kind"], "main_class_missing", "{reply}");
        fs::remove_dir_all(&root).unwrap();
    }


    #[test]
    fn the_instance_arguments_reach_the_command_line() {
        let root = temp_dir("withargs");
        let mut config = sindbad_instance::InstanceConfig::create("x", "26.4.1", 3000, "").unwrap();
        config.settings.jvm_args = "-Dfoo=bar -Dfile.encoding=UTF-8".to_string();
        config.settings.game_args = "--demo".to_string();
        let layout = sindbad_instance::InstanceLayout::new(root.join(&config.id));
        config.save(&layout).unwrap();
        let target = launch_target(&layout.root().to_string_lossy(), "release", 100);
        let target_json =
            serde_json::from_str::<serde_json::Value>(&target).unwrap()["target"].to_string();

        let runtime_dir = root.join("runtimes/jre21");
        fs::create_dir_all(runtime_dir.join("lib/aarch64")).unwrap();
        fs::write(
            runtime_dir.join("runtime.json"),
            r#"{"id":"jre21","java_major":21,"arch":"aarch64","jdk8":false}"#,
        )
        .unwrap();

        // args is empty on purpose: that is the path where Rust builds the
        // command line itself, which is the path the arguments have to join.
        let inputs = serde_json::json!({
            "launchId": "l1",
            "runtimesRoot": root.join("runtimes").to_string_lossy(),
            "deviceTotalRamMb": 3000,
            "screenWidth": 2400,
            "screenHeight": 1080,
            "globalResolutionRatio": 100,
            "assetsDir": "/a",
            "nativesDir": "/n",
            "lwjglNativesDir": "/l",
            "lwjglVersion": "3.4.3",
            "resolvConf": "/r",
            "classpath": ["/a.jar"],
            "rendererId": "egl",
            "accountUsername": "Moza",
            "accountUuid": "uuid",
            "accountTokenSubstituted": true,
            "args": [],
            "env": {},
            "runtimeBoundEnv": [],
            "engineLibraries": ["/libopenal.so"],
            "cwd": "/c",
            "logPath": "/l.log",
            "markerDir": "/m",
            "launchRecordPath": "/rec.json",
            "offlineAccountLogin": false,
            "enableTouchProxy": true,
            "fpeEmulatorModDetected": false,
            "useLocalLanguage": true,
            "hasVulkanBackend": false
        })
        .to_string();

        let version = r#"{"id":"26.4.1","mainClass":"net.minecraft.client.main.Main","javaVersion":{"majorVersion":21}}"#;
        let reply = plan_for_device(&target_json, &inputs, version);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true, "{reply}");
        let args: Vec<String> = value["plan"]["exec"]["args"]
            .as_array()
            .unwrap()
            .iter()
            .map(|value| value.as_str().unwrap().to_string())
            .collect();
        assert!(args.contains(&"-Dfoo=bar".to_string()), "{args:?}");
        assert!(args.contains(&"-Dfile.encoding=UTF-8".to_string()), "{args:?}");
        assert!(args.contains(&"--demo".to_string()), "{args:?}");
        // the JVM arguments come before the main class, the game's after it
        let main = args.iter().position(|arg| arg == "net.minecraft.client.main.Main").unwrap();
        let demo = args.iter().position(|arg| arg == "--demo").unwrap();
        assert!(demo > main, "{args:?}");
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_command_line_rust_builds_carries_the_session_token() {
        // The preview path: args is empty, so Rust builds the command line from the
        // version template. It used to put a literal "0" where the token goes, which
        // looked like a token and was not one. The token now crosses the boundary as
        // accountAccessToken and lands in ${auth_access_token}.
        let root = temp_dir("withtoken");
        let config = sindbad_instance::InstanceConfig::create("x", "26.4.1", 3000, "").unwrap();
        let layout = sindbad_instance::InstanceLayout::new(root.join(&config.id));
        config.save(&layout).unwrap();
        let target = launch_target(&layout.root().to_string_lossy(), "release", 100);
        let target_json =
            serde_json::from_str::<serde_json::Value>(&target).unwrap()["target"].to_string();

        let runtime_dir = root.join("runtimes/jre21");
        fs::create_dir_all(runtime_dir.join("lib/aarch64")).unwrap();
        fs::write(
            runtime_dir.join("runtime.json"),
            r#"{"id":"jre21","java_major":21,"arch":"aarch64","jdk8":false}"#,
        )
        .unwrap();

        let inputs = serde_json::json!({
            "launchId": "l1",
            "runtimesRoot": root.join("runtimes").to_string_lossy(),
            "deviceTotalRamMb": 3000,
            "screenWidth": 2400,
            "screenHeight": 1080,
            "globalResolutionRatio": 100,
            "assetsDir": "/a",
            "nativesDir": "/n",
            "lwjglNativesDir": "/l",
            "lwjglVersion": "3.4.3",
            "resolvConf": "/r",
            "classpath": ["/a.jar"],
            "rendererId": "egl",
            "accountUsername": "Moza",
            "accountUuid": "uuid",
            "accountAccessToken": "test-token",
            "accountTokenSubstituted": true,
            "args": [],
            "env": {},
            "runtimeBoundEnv": [],
            "engineLibraries": ["/libopenal.so"],
            "cwd": "/c",
            "logPath": "/l.log",
            "markerDir": "/m",
            "launchRecordPath": "/rec.json",
            "offlineAccountLogin": false,
            "enableTouchProxy": true,
            "fpeEmulatorModDetected": false,
            "useLocalLanguage": true,
            "hasVulkanBackend": false
        })
        .to_string();

        let version = r#"{"id":"26.4.1","mainClass":"net.minecraft.client.main.Main","javaVersion":{"majorVersion":21},"arguments":{"game":["--username","${auth_player_name}","--accessToken","${auth_access_token}"]}}"#;
        let reply = plan_for_device(&target_json, &inputs, version);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true, "{reply}");
        assert_eq!(value["plan"]["account"]["access_token"], "test-token");
        let args: Vec<String> = value["plan"]["exec"]["args"]
            .as_array()
            .unwrap()
            .iter()
            .map(|value| value.as_str().unwrap().to_string())
            .collect();
        let at = args.iter().position(|a| a == "--accessToken").expect("no --accessToken in the command line");
        assert_eq!(args[at + 1], "test-token", "the token did not reach the command line: {args:?}");
        assert!(!args.iter().any(|a| a == "0"), "a literal 0 is still in the command line: {args:?}");
        fs::remove_dir_all(&root).unwrap();
    }

    fn temp_dir(name: &str) -> std::path::PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-jni-runtime-{}-{}", std::process::id(), name));
        let _ = fs::remove_dir_all(&path);
        fs::create_dir_all(&path).unwrap();
        path
    }

    fn unpack_java(root: &std::path::Path, id: &str, jdk8: bool) {
        let dir = root.join(id);
        let bin = if jdk8 {
            dir.join("jre").join("bin")
        } else {
            dir.join("bin")
        };
        fs::create_dir_all(&bin).unwrap();
        fs::write(bin.join("java"), b"#!/bin/sh\n").unwrap();
    }

    #[test]
    fn sealing_an_unpacked_runtime_makes_discovery_find_it() {
        let root = temp_dir("seal");
        let runtimes = root.join("runtimes");
        unpack_java(&runtimes, "jre25", false);

        let empty: serde_json::Value =
            serde_json::from_str(&runtime_list(&runtimes.to_string_lossy())).unwrap();
        assert_eq!(empty["runtimes"].as_array().unwrap().len(), 0);

        let reply = runtime_seal(
            &runtimes.to_string_lossy(),
            "jre25",
            r#"{"java_major":25,"arch":"aarch64","source":"assets"}"#,
        );
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], true, "{reply}");
        assert_eq!(value["runtime"]["id"], "jre25");
        assert_eq!(value["runtime"]["javaMajor"], 25);
        assert_eq!(
            value["runtime"]["javaHome"],
            runtimes.join("jre25").to_string_lossy().to_string()
        );

        let listed: serde_json::Value =
            serde_json::from_str(&runtime_list(&runtimes.to_string_lossy())).unwrap();
        assert_eq!(listed["runtimes"].as_array().unwrap().len(), 1);
        assert_eq!(listed["runtimes"][0]["source"], "assets");

        let got: serde_json::Value =
            serde_json::from_str(&runtime_get(&runtimes.to_string_lossy(), "jre25")).unwrap();
        assert_eq!(got["runtime"]["id"], "jre25");
        let missing: serde_json::Value =
            serde_json::from_str(&runtime_get(&runtimes.to_string_lossy(), "jre8")).unwrap();
        assert!(missing["runtime"].is_null());
    }

    #[test]
    fn a_jdk8_runtime_gets_jre_as_its_home_and_a_spec_id_must_match() {
        let root = temp_dir("jdk8");
        let runtimes = root.join("runtimes");
        unpack_java(&runtimes, "jre8", true);
        let reply = runtime_seal(
            &runtimes.to_string_lossy(),
            "jre8",
            r#"{"java_major":8,"jdk8":true}"#,
        );
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(
            value["runtime"]["javaHome"],
            runtimes.join("jre8").join("jre").to_string_lossy().to_string()
        );

        let mismatch = runtime_seal(
            &runtimes.to_string_lossy(),
            "jre8",
            r#"{"id":"jre17","java_major":17}"#,
        );
        let value: serde_json::Value = serde_json::from_str(&mismatch).unwrap();
        assert_eq!(value["ok"], false);
        assert!(
            value["error"].as_str().unwrap().contains("but the id given is"),
            "{mismatch}"
        );

        let traversal = runtime_seal(&runtimes.to_string_lossy(), "../etc", "{}");
        let value: serde_json::Value = serde_json::from_str(&traversal).unwrap();
        assert_eq!(value["ok"], false);
    }

    #[test]
    fn sealing_without_a_java_binary_is_refused_through_the_bridge() {
        let root = temp_dir("nojava");
        let runtimes = root.join("runtimes");
        fs::create_dir_all(runtimes.join("jre21")).unwrap();
        let reply = runtime_seal(&runtimes.to_string_lossy(), "jre21", r#"{"java_major":21}"#);
        let value: serde_json::Value = serde_json::from_str(&reply).unwrap();
        assert_eq!(value["ok"], false);
        assert!(
            value["error"].as_str().unwrap().contains("missing bin/java"),
            "{reply}"
        );
        assert!(!runtimes.join("jre21").join("runtime.json").exists());
    }
}
