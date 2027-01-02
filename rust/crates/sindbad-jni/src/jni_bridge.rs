//! The `Java_...` entry points. Each one reads strings, calls the pure function
//! in the crate root, and hands a string back. Nothing here decides anything.

use jni::JNIEnv;
use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jlong, jstring};
use std::ptr::null_mut;

fn read(env: &mut JNIEnv<'_>, value: &JString<'_>) -> Option<String> {
    env.get_string(value).ok().map(|text| text.into())
}

fn write(env: &mut JNIEnv<'_>, value: String) -> jstring {
    match env.new_string(value) {
        Ok(text) => text.into_raw(),
        Err(_) => null_mut(),
    }
}

macro_rules! read_or_reply {
    ($env:expr, $($name:ident),+) => {
        $(
            let Some($name) = read(&mut $env, &$name) else {
                return write(&mut $env, crate::error_reply(concat!("could not read ", stringify!($name))));
            };
        )+
    };
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeVersionList(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    manifest: JString<'_>,
    filter: JString<'_>,
) -> jstring {
    read_or_reply!(env, manifest, filter);
    write(&mut env, crate::version_list(&manifest, &filter))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstallPlan(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    version_json: JString<'_>,
    request_json: JString<'_>,
    asset_index_json: JString<'_>,
) -> jstring {
    read_or_reply!(env, version_json, request_json, asset_index_json);
    write(
        &mut env,
        crate::install_plan(&version_json, &request_json, &asset_index_json),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeLoaderInstallPlan(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    request_json: JString<'_>,
) -> jstring {
    read_or_reply!(env, request_json);
    write(&mut env, crate::loader_install_plan(&request_json))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeLaunchPlan(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    version_json: JString<'_>,
    context_json: JString<'_>,
) -> jstring {
    read_or_reply!(env, version_json, context_json);
    write(&mut env, crate::launch_plan(&version_json, &context_json))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeSessionBegin(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    plan_json: JString<'_>,
) -> jstring {
    read_or_reply!(env, plan_json);
    write(&mut env, crate::session_begin(&plan_json))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeSessionAddBytes(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    session: jlong,
    task_id: JString<'_>,
    bytes: jlong,
) -> jstring {
    read_or_reply!(env, task_id);
    let bytes = bytes.max(0) as u64;
    write(
        &mut env,
        crate::session_add_bytes(session as u64, &task_id, bytes),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeSessionSetSize(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    session: jlong,
    task_id: JString<'_>,
    size: jlong,
) -> jstring {
    read_or_reply!(env, task_id);
    let size = size.max(0) as u64;
    write(
        &mut env,
        crate::session_set_size(session as u64, &task_id, size),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeSessionFinish(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    session: jlong,
    task_id: JString<'_>,
) -> jstring {
    read_or_reply!(env, task_id);
    write(&mut env, crate::session_finish(session as u64, &task_id))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeSessionFail(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    session: jlong,
    task_id: JString<'_>,
    message: JString<'_>,
) -> jstring {
    read_or_reply!(env, task_id, message);
    write(
        &mut env,
        crate::session_fail(session as u64, &task_id, &message),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeSessionProgress(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    session: jlong,
) -> jstring {
    write(&mut env, crate::session_progress(session as u64))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeSessionEnd(
    _env: JNIEnv<'_>,
    _this: JObject<'_>,
    session: jlong,
) {
    crate::session_end(session as u64);
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceCreate(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    name: JString<'_>,
    version_id: JString<'_>,
    total_ram_mb: jlong,
    now: JString<'_>,
) -> jstring {
    read_or_reply!(env, root, name, version_id, now);
    let total_ram_mb = total_ram_mb.max(0) as u64;
    write(
        &mut env,
        crate::instance_create(&root, &name, &version_id, total_ram_mb, &now),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceList(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
) -> jstring {
    read_or_reply!(env, root);
    write(&mut env, crate::instance_list(&root))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeGlobalDefaults(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    total_ram_mb: jlong,
) -> jstring {
    read_or_reply!(env, root);
    let ram = total_ram_mb.max(0) as u64;
    write(&mut env, crate::global_defaults(&root, ram))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeGlobalDefaultsSave(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    defaults_json: JString<'_>,
) -> jstring {
    read_or_reply!(env, root, defaults_json);
    write(&mut env, crate::global_defaults_save(&root, &defaults_json))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceSize(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    id: JString<'_>,
) -> jstring {
    read_or_reply!(env, root, id);
    write(&mut env, crate::instance_size(&root, &id))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeVerifyFile(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    path: JString<'_>,
    expected_sha1: JString<'_>,
) -> jstring {
    read_or_reply!(env, path, expected_sha1);
    write(&mut env, crate::verify_file(&path, &expected_sha1))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeFormatBytes(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    bytes: jlong,
) -> jstring {
    write(&mut env, crate::format_size(bytes.max(0) as u64))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeLaunchTarget(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    instance_root: JString<'_>,
    version_type: JString<'_>,
    global_ratio: jlong,
) -> jstring {
    read_or_reply!(env, instance_root, version_type);
    let ratio = global_ratio.clamp(0, 300) as u32;
    write(
        &mut env,
        crate::launch_target(&instance_root, &version_type, ratio),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeLaunchPlanForDevice(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    target_json: JString<'_>,
    inputs_json: JString<'_>,
    version_json: JString<'_>,
) -> jstring {
    read_or_reply!(env, target_json, inputs_json, version_json);
    write(
        &mut env,
        crate::plan_for_device(&target_json, &inputs_json, &version_json),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeRuntimeSeal(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    runtimes_root: JString<'_>,
    id: JString<'_>,
    spec: JString<'_>,
) -> jstring {
    read_or_reply!(env, runtimes_root, id, spec);
    write(&mut env, crate::runtime_seal(&runtimes_root, &id, &spec))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeRuntimeList(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    runtimes_root: JString<'_>,
) -> jstring {
    read_or_reply!(env, runtimes_root);
    write(&mut env, crate::runtime_list(&runtimes_root))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeRuntimeGet(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    runtimes_root: JString<'_>,
    id: JString<'_>,
) -> jstring {
    read_or_reply!(env, runtimes_root, id);
    write(&mut env, crate::runtime_get(&runtimes_root, &id))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceGet(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    id: JString<'_>,
) -> jstring {
    read_or_reply!(env, root, id);
    write(&mut env, crate::instance_get(&root, &id))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceSave(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    id: JString<'_>,
    config_json: JString<'_>,
) -> jstring {
    read_or_reply!(env, root, id, config_json);
    write(&mut env, crate::instance_save(&root, &id, &config_json))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceRename(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    id: JString<'_>,
    new_name: JString<'_>,
) -> jstring {
    read_or_reply!(env, root, id, new_name);
    write(&mut env, crate::instance_rename(&root, &id, &new_name))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceDelete(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    id: JString<'_>,
) -> jstring {
    read_or_reply!(env, root, id);
    write(&mut env, crate::instance_delete(&root, &id))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceApplyGraphics(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    id: JString<'_>,
    setting: JString<'_>,
    client_declares_key: jboolean,
) -> jstring {
    read_or_reply!(env, root, id, setting);
    write(
        &mut env,
        crate::instance_apply_graphics(&root, &id, &setting, client_declares_key != 0),
    )
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeRenderers(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
) -> jstring {
    write(&mut env, crate::renderers())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_sindbad_launcher_next_core_RustCore_nativeInstanceMarkPlayed(
    mut env: JNIEnv<'_>,
    _this: JObject<'_>,
    root: JString<'_>,
    id: JString<'_>,
    now: JString<'_>,
) -> jstring {
    read_or_reply!(env, root, id, now);
    write(&mut env, crate::instance_mark_played(&root, &id, &now))
}
