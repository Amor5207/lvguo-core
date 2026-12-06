#include <napi/native_api.h>
#include <cstdlib>
#include <cstring>
#include <string>
#include "lvguo_core.h"

namespace {

std::string GetUtf8Arg(napi_env env, napi_value val) {
    napi_valuetype t = napi_undefined;
    if (napi_typeof(env, val, &t) != napi_ok || t != napi_string) {
        return {};
    }
    size_t len = 0;
    if (napi_get_value_string_utf8(env, val, nullptr, 0, &len) != napi_ok) {
        return {};
    }
    std::string out(len, '\0');
    size_t copied = 0;
    if (len > 0) {
        napi_get_value_string_utf8(env, val, out.data(), len + 1, &copied);
        out.resize(copied);
    }
    return out;
}

napi_value MakeOwnedStringAndFree(napi_env env, char *ptr) {
    if (!ptr) {
        napi_value null_val = nullptr;
        napi_get_null(env, &null_val);
        return null_val;
    }
    napi_value out = nullptr;
    napi_create_string_utf8(env, ptr, std::strlen(ptr), &out);
    lvguo_free(ptr);
    return out;
}

napi_value AbiVersion(napi_env env, napi_callback_info /*info*/) {
    napi_value out = nullptr;
    napi_create_uint32(env, lvguo_core_abi_version(), &out);
    return out;
}

napi_value Version(napi_env env, napi_callback_info /*info*/) {
    const char *v = lvguo_core_version();
    napi_value out = nullptr;
    napi_create_string_utf8(env, v ? v : "", NAPI_AUTO_LENGTH, &out);
    return out;
}

napi_value InitCore(napi_env env, napi_callback_info info) {
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::string cfg = argc >= 1 ? GetUtf8Arg(env, args[0]) : "";
    char *res = lvguo_init(cfg.empty() ? nullptr : cfg.c_str());
    return MakeOwnedStringAndFree(env, res);
}

napi_value CallSync(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::string action = argc >= 1 ? GetUtf8Arg(env, args[0]) : "";
    std::string params = argc >= 2 ? GetUtf8Arg(env, args[1]) : "{}";
    char *res = lvguo_call(action.c_str(), params.empty() ? "{}" : params.c_str());
    return MakeOwnedStringAndFree(env, res);
}

struct AsyncCallCtx {
    napi_async_work work = nullptr;
    napi_deferred deferred = nullptr;
    std::string action;
    std::string params;
    char *result = nullptr;
};

void ExecuteCallAsync(napi_env /*env*/, void *data) {
    auto *ctx = static_cast<AsyncCallCtx *>(data);
    ctx->result = lvguo_call(
        ctx->action.c_str(),
        ctx->params.empty() ? "{}" : ctx->params.c_str()
    );
}

void CompleteCallAsync(napi_env env, napi_status status, void *data) {
    auto *ctx = static_cast<AsyncCallCtx *>(data);
    if (status == napi_ok && ctx->result) {
        napi_value str = MakeOwnedStringAndFree(env, ctx->result);
        ctx->result = nullptr;
        napi_resolve_deferred(env, ctx->deferred, str);
    } else {
        if (ctx->result) {
            lvguo_free(ctx->result);
            ctx->result = nullptr;
        }
        napi_value err_msg = nullptr;
        napi_create_string_utf8(env, "lvguo_call async execution failed", NAPI_AUTO_LENGTH, &err_msg);
        napi_value err_obj = nullptr;
        napi_create_error(env, nullptr, err_msg, &err_obj);
        napi_reject_deferred(env, ctx->deferred, err_obj);
    }
    napi_delete_async_work(env, ctx->work);
    delete ctx;
}

napi_value CallAsync(napi_env env, napi_callback_info info) {
    size_t argc = 2;
    napi_value args[2] = {nullptr, nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);

    auto *ctx = new AsyncCallCtx();
    ctx->action = argc >= 1 ? GetUtf8Arg(env, args[0]) : "";
    ctx->params = argc >= 2 ? GetUtf8Arg(env, args[1]) : "{}";

    napi_value promise = nullptr;
    napi_create_promise(env, &ctx->deferred, &promise);

    napi_value work_name = nullptr;
    napi_create_string_utf8(env, "lvguo_call", NAPI_AUTO_LENGTH, &work_name);
    napi_create_async_work(env, nullptr, work_name, ExecuteCallAsync, CompleteCallAsync, ctx, &ctx->work);
    napi_queue_async_work(env, ctx->work);
    return promise;
}

napi_value StartHttp(napi_env env, napi_callback_info info) {
    size_t argc = 3;
    napi_value args[3] = {nullptr, nullptr, nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::string bind_addr = argc >= 1 ? GetUtf8Arg(env, args[0]) : "127.0.0.1:0";
    std::string static_dir = argc >= 2 ? GetUtf8Arg(env, args[1]) : "";
    std::string caps_json = argc >= 3 ? GetUtf8Arg(env, args[2]) : "";
    char *res = lvguo_start_http(
        bind_addr.empty() ? "127.0.0.1:0" : bind_addr.c_str(),
        static_dir.empty() ? nullptr : static_dir.c_str(),
        caps_json.empty() ? nullptr : caps_json.c_str()
    );
    return MakeOwnedStringAndFree(env, res);
}

napi_value ShutdownCore(napi_env env, napi_callback_info /*info*/) {
    lvguo_shutdown();
    napi_value undef = nullptr;
    napi_get_undefined(env, &undef);
    return undef;
}

napi_value ReviveMedia(napi_env env, napi_callback_info /*info*/) {
    lvguo_media_revive();
    napi_value undef = nullptr;
    napi_get_undefined(env, &undef);
    return undef;
}

napi_value InitModule(napi_env env, napi_value exports) {
    napi_property_descriptor desc[] = {
        {"abiVersion", nullptr, AbiVersion, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"version", nullptr, Version, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"init", nullptr, InitCore, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"call", nullptr, CallAsync, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"callSync", nullptr, CallSync, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"startHttp", nullptr, StartHttp, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"reviveMedia", nullptr, ReviveMedia, nullptr, nullptr, nullptr, napi_default, nullptr},
        {"shutdown", nullptr, ShutdownCore, nullptr, nullptr, nullptr, napi_default, nullptr},
    };
    napi_define_properties(env, exports, sizeof(desc) / sizeof(desc[0]), desc);
    return exports;
}

}  // namespace

static napi_module lvguoCoreModule = {
    1,
    0,
    nullptr,
    InitModule,
    "lvguo_core_napi",
    nullptr,
    {0},
};

extern "C" __attribute__((constructor)) void RegisterLvguoCoreModule(void) {
    napi_module_register(&lvguoCoreModule);
}
