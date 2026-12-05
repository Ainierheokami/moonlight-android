//! JNI bridge for `com.limelight.heokami.easytier.EasyTierNative`.
//!
//! Runs EasyTier network instances inside the app process without a TUN device: the instance joins
//! the virtual network through its userspace stack, and the streams reach a host through the
//! instance's `[[port_forward]]` entries on a loopback address. Android's VPN slot stays free.
//!
//! Every function that fails throws `IllegalStateException`; a panic in the core is turned into
//! one as well.

use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::LazyLock;

use dashmap::DashMap;
use easytier::{
    common::config::{ConfigFileControl, ConfigLoader as _, TomlConfigLoader},
    instance_manager::NetworkInstanceManager,
};
use jni::{
    JNIEnv,
    objects::{JClass, JString},
    sys::jstring,
};

static MANAGER: LazyLock<NetworkInstanceManager> = LazyLock::new(NetworkInstanceManager::new);
/// Instance name (from the config's `instance_name`) to the manager's id.
static INSTANCES: LazyLock<DashMap<String, uuid::Uuid>> = LazyLock::new(DashMap::new);

/// Runs `f`, turning an error or a panic into a pending Java exception. Returns `None` then.
fn guarded<T>(env: &mut JNIEnv, f: impl FnOnce(&mut JNIEnv) -> Result<T, String>) -> Option<T> {
    let result = catch_unwind(AssertUnwindSafe(|| f(env))).unwrap_or_else(|panic| {
        let message = panic
            .downcast_ref::<&str>()
            .map(|s| s.to_string())
            .or_else(|| panic.downcast_ref::<String>().cloned())
            .unwrap_or_else(|| "unknown panic".to_owned());
        Err(format!("EasyTier panicked: {message}"))
    });
    match result {
        Ok(value) => Some(value),
        Err(message) => {
            let _ = env.throw_new("java/lang/IllegalStateException", message);
            None
        }
    }
}

fn read_string(env: &mut JNIEnv, value: &JString) -> Result<String, String> {
    if value.is_null() {
        return Err("null argument".to_owned());
    }
    env.get_string(value)
        .map(Into::into)
        .map_err(|e| format!("invalid string argument: {e}"))
}

fn new_string(env: &mut JNIEnv, value: Option<String>) -> Result<jstring, String> {
    match value {
        None => Ok(std::ptr::null_mut()),
        Some(value) => env
            .new_string(value)
            .map(|s| s.into_raw())
            .map_err(|e| format!("could not create a Java string: {e}")),
    }
}

/// Parses a config and checks that it runs without TUN: this bridge never hands the core a TUN
/// device, so a config that asks for one could not carry traffic.
fn parse_config(toml: &str) -> Result<TomlConfigLoader, String> {
    let config = TomlConfigLoader::new_from_str(toml).map_err(|e| format!("invalid config: {e}"))?;
    if !config.get_flags().no_tun {
        return Err("the config must set no_tun = true".to_owned());
    }
    Ok(config)
}

/// Stops every instance except `keep`.
fn retain(keep: Vec<uuid::Uuid>) -> Result<(), String> {
    MANAGER
        .retain_network_instance(keep.clone())
        .map(|_| ())
        .map_err(|e| format!("could not stop instances: {e}"))?;
    INSTANCES.retain(|_, id| keep.contains(id));
    Ok(())
}

/// Returns null when `config` is a valid no-TUN config, or the reason it is not.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_limelight_heokami_easytier_EasyTierNative_checkConfig(
    mut env: JNIEnv,
    _class: JClass,
    config: JString,
) -> jstring {
    guarded(&mut env, |env| {
        let toml = read_string(env, &config)?;
        let problem = parse_config(&toml).err();
        new_string(env, problem)
    })
    .unwrap_or(std::ptr::null_mut())
}

/// Starts the instance described by `config`. An instance of the same name is replaced.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_limelight_heokami_easytier_EasyTierNative_start(
    mut env: JNIEnv,
    _class: JClass,
    config: JString,
) {
    guarded(&mut env, |env| {
        let toml = read_string(env, &config)?;
        let config = parse_config(&toml)?;
        let name = config.get_inst_name();
        if let Some((_, previous)) = INSTANCES.remove(&name) {
            let keep: Vec<uuid::Uuid> = INSTANCES.iter().map(|e| *e.value()).filter(|id| *id != previous).collect();
            retain(keep)?;
        }
        let id = MANAGER
            .run_network_instance(config, false, ConfigFileControl::STATIC_CONFIG)
            .map_err(|e| format!("could not start EasyTier: {e}"))?;
        INSTANCES.insert(name, id);
        Ok(())
    });
}

/// Stops the named instance. Unknown names are ignored.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_limelight_heokami_easytier_EasyTierNative_stop(
    mut env: JNIEnv,
    _class: JClass,
    name: JString,
) {
    guarded(&mut env, |env| {
        let name = read_string(env, &name)?;
        let Some((_, stopped)) = INSTANCES.remove(&name) else {
            return Ok(());
        };
        let keep: Vec<uuid::Uuid> = INSTANCES.iter().map(|e| *e.value()).filter(|id| *id != stopped).collect();
        retain(keep)
    });
}

/// Stops every instance.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_limelight_heokami_easytier_EasyTierNative_stopAll(
    mut env: JNIEnv,
    _class: JClass,
) {
    guarded(&mut env, |_| retain(Vec::new()));
}

/// The named instance's running info as JSON (peers, routes, its virtual address, the last error),
/// or null when no such instance runs.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_limelight_heokami_easytier_EasyTierNative_runningInfo(
    mut env: JNIEnv,
    _class: JClass,
    name: JString,
) -> jstring {
    guarded(&mut env, |env| {
        let name = read_string(env, &name)?;
        let Some(id) = INSTANCES.get(&name).map(|e| *e.value()) else {
            return new_string(env, None);
        };
        let infos = MANAGER
            .collect_network_infos_sync()
            .map_err(|e| format!("could not read the network state: {e}"))?;
        let json = match infos.get(&id) {
            Some(info) => Some(serde_json::to_string(info).map_err(|e| format!("could not encode the network state: {e}"))?),
            None => None,
        };
        new_string(env, json)
    })
    .unwrap_or(std::ptr::null_mut())
}
