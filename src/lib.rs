//! E-Book by EVECTUM.
pub mod journal;
pub mod publisher;
pub mod reminder;
mod screen;
mod text;

#[cfg(target_os = "android")]
#[no_mangle]
pub extern "system" fn Java_online_evectum_ebook_Main_dispatch(
    mut env: jni::JNIEnv,
    _class: jni::objects::JClass,
    state: jni::objects::JString,
    request: jni::objects::JString,
) -> jni::sys::jstring {
    let result = (|| -> Result<String, String> {
        let state: String = env.get_string(&state).map_err(|_| "data")?.into();
        let req: String = env.get_string(&request).map_err(|_| "data")?.into();
        let req = serde_json::from_str(&req).map_err(|_| "command")?;
        Ok(journal::command(&state, req)?.to_string())
    })();
    let out = result.unwrap_or_else(|e| serde_json::json!({"error":e}).to_string());
    env.new_string(out)
        .map(|v| v.into_raw())
        .unwrap_or(std::ptr::null_mut())
}
