import Foundation
import LvguoCore

public enum LvguoCoreError: Error, LocalizedError {
    case emptyResponse
    case invalidUtf8
    case invalidJson
    case coreError(String)

    public var errorDescription: String? {
        switch self {
        case .emptyResponse:
            return "lvguo_core returned null pointer"
        case .invalidUtf8:
            return "lvguo_core returned invalid UTF-8"
        case .invalidJson:
            return "lvguo_core returned invalid JSON"
        case .coreError(let msg):
            return msg
        }
    }
}

/// Swift wrapper for `liblvguo_core.a` / `LvguoCore.xcframework` C-ABI.
public final class LvguoCoreBridge {
    public static var abiVersion: UInt32 {
        lvguo_core_abi_version()
    }

    public static var version: String {
        guard let ptr = lvguo_core_version() else { return "" }
        return String(cString: ptr)
    }

    /// Initialize global core runtime once at app startup.
    @discardableResult
    public static func initCore(dataDir: String, hostKind: String = "ios", updateMode: String = "disabled") throws -> [String: Any] {
        let cfg: [String: Any] = [
            "dataDir": dataDir,
            "hostKind": hostKind,
            "updateMode": updateMode,
            "lowMemory": true
        ]
        let raw = try serializeJson(cfg)
        return try raw.withCString { cStr in
            try parseOwnedResult(lvguo_init(cStr))
        }
    }

    /// Call any Core Action listed in `sdk/API_SPEC.md`.
    public static func call(action: String, params: [String: Any] = [:]) throws -> Any {
        let paramsStr = try serializeJson(params)
        let res = try action.withCString { actPtr in
            try paramsStr.withCString { paramPtr in
                try parseOwnedResult(lvguo_call(actPtr, paramPtr))
            }
        }
        return res["data"] as Any
    }

    /// Start embedded lightweight HTTP + media decryption server (e.g. `127.0.0.1:0`).
    @discardableResult
    public static func startHttp(bindAddr: String = "127.0.0.1:0", staticDir: String? = nil, capsJson: String? = nil) throws -> [String: Any] {
        return try bindAddr.withCString { bindPtr in
            let ptr: UnsafeMutablePointer<CChar>?
            if let sDir = staticDir {
                ptr = sDir.withCString { sPtr in
                    if let cJson = capsJson {
                        return cJson.withCString { cPtr in lvguo_start_http(bindPtr, sPtr, cPtr) }
                    }
                    return lvguo_start_http(bindPtr, sPtr, nil)
                }
            } else if let cJson = capsJson {
                ptr = cJson.withCString { cPtr in lvguo_start_http(bindPtr, nil, cPtr) }
            } else {
                ptr = lvguo_start_http(bindPtr, nil, nil)
            }
            return try parseOwnedResult(ptr)
        }
    }

    public static func reviveMediaServer() {
        lvguo_media_revive()
    }

    public static func shutdown() {
        lvguo_shutdown()
    }

    private static func serializeJson(_ obj: Any) throws -> String {
        let data = try JSONSerialization.data(withJSONObject: obj, options: [])
        guard let str = String(data: data, encoding: .utf8) else {
            throw LvguoCoreError.invalidUtf8
        }
        return str
    }

    private static func parseOwnedResult(_ ptr: UnsafeMutablePointer<CChar>?) throws -> [String: Any] {
        guard let ptr else {
            throw LvguoCoreError.emptyResponse
        }
        defer { lvguo_free(ptr) }
        let jsonStr = String(cString: ptr)
        guard let data = jsonStr.data(using: .utf8) else {
            throw LvguoCoreError.invalidUtf8
        }
        guard let obj = try JSONSerialization.jsonObject(with: data, options: []) as? [String: Any] else {
            throw LvguoCoreError.invalidJson
        }
        if (obj["ok"] as? Bool) != true {
            let msg = (obj["error"] as? String) ?? "unknown error"
            throw LvguoCoreError.coreError(msg)
        }
        return obj
    }
}
