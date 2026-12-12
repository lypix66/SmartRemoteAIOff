import Foundation

enum RemoteKey {
    case up, down, left, right, ok, back, home, menu, playPause, rewind, forward, volumeUp, volumeDown, mute, power
}

enum RemoteError: LocalizedError {
    case asleep, notPaired, badCode, unsupported, http(Int), message(String)

    var errorDescription: String? {
        switch self {
        case .asleep: return "La TV ne répond pas. Allume-la avec sa télécommande puis réessaie 🐾"
        case .notPaired: return "La TV ne reconnaît plus le téléphone : refais l'appairage."
        case .badCode: return "Code incorrect ou expiré, réessaie."
        case .unsupported: return "Cette touche n'existe pas sur cette TV."
        case .http(let c): return "La TV a répondu une erreur (\(c))."
        case .message(let m): return m
        }
    }
}

/// Plain HTTP helper for LAN devices (allowed by NSAllowsLocalNetworking).
enum LanHTTP {
    static func request(_ url: String, method: String = "GET", timeout: TimeInterval = 3) async throws -> (Int, String) {
        guard let u = URL(string: url) else { throw RemoteError.message("Adresse invalide") }
        var r = URLRequest(url: u, timeoutInterval: timeout)
        r.httpMethod = method
        if method == "POST" { r.httpBody = Data() }
        let (data, resp) = try await URLSession.shared.data(for: r)
        return ((resp as? HTTPURLResponse)?.statusCode ?? 0, String(decoding: data, as: UTF8.self))
    }
}

/// Amazon's local Fire TV API (also TCL "Fire TV Edition" TVs): HTTPS 8080 with a self-signed
/// certificate, DIAL wake on 8009, one-time 4-digit PIN pairing that yields a durable client token.
/// Protocol reference: github.com/AustrianCanvasSociety/firehose-remote docs/protocol.md (MIT).
final class FireTVClient: NSObject, URLSessionDelegate {
    static let apiKey = "0987654321" // constant on every device; the client token is the real auth
    let host: String
    var token: String?
    private var lastScan = Date.distantPast
    private lazy var session: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = 3
        return URLSession(configuration: cfg, delegate: self, delegateQueue: nil)
    }()

    init(host: String, token: String?) {
        self.host = host
        self.token = token
    }

    // Accept the TV's self-signed certificate, only for this TV's own address.
    func urlSession(_ session: URLSession, didReceive challenge: URLAuthenticationChallenge) async -> (URLSession.AuthChallengeDisposition, URLCredential?) {
        if challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust,
           challenge.protectionSpace.host == host, let trust = challenge.protectionSpace.serverTrust {
            return (.useCredential, URLCredential(trust: trust))
        }
        return (.performDefaultHandling, nil)
    }

    @discardableResult
    func call(_ method: String, _ path: String, body: [String: String]? = nil, timeout: TimeInterval = 2) async throws -> (Int, [String: Any]) {
        guard let url = URL(string: "https://\(host):8080\(path)") else { throw RemoteError.message("Adresse invalide") }
        var r = URLRequest(url: url, timeoutInterval: timeout)
        r.httpMethod = method
        r.setValue(Self.apiKey, forHTTPHeaderField: "X-Api-Key")
        r.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        if let token { r.setValue(token, forHTTPHeaderField: "X-Client-Token") }
        if method == "POST" { r.httpBody = try JSONSerialization.data(withJSONObject: body ?? [:]) }
        if method == "POST" && body == nil { r.httpBody = Data() }
        let (data, resp) = try await session.data(for: r)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        let json = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] ?? [:]
        return (code, json)
    }

    func isAwake() async -> Bool {
        do { _ = try await call("GET", "/v1/FireTV/status", timeout: 1.2); return true } catch { return false }
    }

    /// DIAL wake, then poll until the API answers (an idle Fire TV refuses port 8080).
    func wake(deadline: TimeInterval = 10) async -> Bool {
        if await isAwake() { return true }
        let end = Date().addingTimeInterval(deadline)
        var lastWake = Date.distantPast
        while Date() < end {
            if Date().timeIntervalSince(lastWake) > 2.4 {
                _ = try? await LanHTTP.request("http://\(host):8009/apps/FireTVRemote", method: "POST")
                lastWake = Date()
            }
            if await isAwake() { return true }
            try? await Task.sleep(nanoseconds: 300_000_000)
        }
        return false
    }

    func displayPin(name: String) async throws {
        guard await wake() else { throw RemoteError.asleep }
        let (code, _) = try await call("POST", "/v1/FireTV/pin/display", body: ["friendlyName": name], timeout: 6)
        guard (200..<300).contains(code) else { throw RemoteError.http(code) }
    }

    /// Returns the client token. "OK" in description means "not minted yet": retry.
    func verifyPin(_ pin: String) async throws -> String {
        for attempt in 0..<3 {
            let (code, json) = try await call("POST", "/v1/FireTV/pin/verify", body: ["pin": pin], timeout: 6)
            if [400, 401, 403].contains(code) { throw RemoteError.badCode }
            guard (200..<300).contains(code) else { throw RemoteError.http(code) }
            if let t = json["description"] as? String, !t.isEmpty, t != "OK" { return t }
            if attempt < 2 { try await Task.sleep(nanoseconds: 1_000_000_000) }
        }
        throw RemoteError.message("La TV n'a pas confirmé l'appairage, réessaie.")
    }

    /// Authenticated call that wakes the TV and retries once if it does not answer.
    private func send(_ method: String, _ path: String, body: [String: String]? = nil) async throws {
        var result: (Int, [String: Any])
        do {
            result = try await call(method, path, body: body, timeout: 1.5)
        } catch {
            guard await wake(deadline: 6) else { throw RemoteError.asleep }
            result = try await call(method, path, body: body, timeout: 3)
        }
        if result.0 == 401 || result.0 == 403 { throw RemoteError.notPaired }
        if result.0 == 404 || result.0 == 405 { throw RemoteError.unsupported }
    }

    func connect() async throws {
        guard await wake() else { throw RemoteError.asleep }
        let (code, _) = try await call("GET", "/v1/FireTV")
        if code == 401 || code == 403 { throw RemoteError.notPaired }
    }

    func press(_ key: RemoteKey) async throws {
        switch key {
        case .ok:
            // OK is a keyed press: keyDown, ~220 ms (what the official app uses), keyUp.
            try await send("POST", "/v1/FireTV?action=select", body: ["keyActionType": "keyDown"])
            try await Task.sleep(nanoseconds: 220_000_000)
            try await send("POST", "/v1/FireTV?action=select", body: ["keyActionType": "keyUp"])
        case .playPause:
            try await send("POST", "/v1/media?action=play")
        case .rewind, .forward:
            // Each scan raises the shuttle speed: ignore rapid repeats.
            guard Date().timeIntervalSince(lastScan) > 0.8 else { return }
            lastScan = Date()
            try await send("POST", "/v1/media?action=scan",
                           body: ["direction": key == .rewind ? "back" : "forward", "durationInSeconds": "10", "speed": "1"])
        default:
            let action: String
            switch key {
            case .up: action = "dpad_up"
            case .down: action = "dpad_down"
            case .left: action = "dpad_left"
            case .right: action = "dpad_right"
            case .back: action = "back"
            case .home: action = "home"
            case .menu: action = "menu"
            case .volumeUp: action = "volume_up"
            case .volumeDown: action = "volume_down"
            case .mute: action = "mute"
            case .power: action = "power"
            default: throw RemoteError.unsupported
            }
            // A body-less directional POST is one complete press: nothing is left held on the TV.
            try await send("POST", "/v1/FireTV?action=\(action)")
        }
    }

    func type(_ text: String) async throws {
        for c in text { try await send("POST", "/v1/FireTV/text", body: ["text": String(c)]) }
    }

    static func probe(_ host: String) async -> Bool {
        guard let (code, body) = try? await LanHTTP.request("http://\(host):8009/apps/FireTVRemote", timeout: 2.5) else { return false }
        return code == 200 && body.contains("FireTVRemote")
    }
}

/// Roku External Control Protocol (TCL Roku TV): HTTP 8060, no pairing.
struct RokuClient {
    let host: String

    func press(_ key: RemoteKey) async throws {
        let name: String
        switch key {
        case .up: name = "Up"
        case .down: name = "Down"
        case .left: name = "Left"
        case .right: name = "Right"
        case .ok: name = "Select"
        case .back: name = "Back"
        case .home: name = "Home"
        case .menu: name = "Info"
        case .playPause: name = "Play"
        case .rewind: name = "Rev"
        case .forward: name = "Fwd"
        case .volumeUp: name = "VolumeUp"
        case .volumeDown: name = "VolumeDown"
        case .mute: name = "VolumeMute"
        case .power: name = "Power"
        }
        try await post("/keypress/\(name)")
    }

    func type(_ text: String) async throws {
        for c in text {
            let enc = String(c).addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
            try await post("/keypress/Lit_\(enc)")
        }
    }

    private func post(_ path: String) async throws {
        let (code, _) = try await LanHTTP.request("http://\(host):8060\(path)", method: "POST")
        if code == 403 { throw RemoteError.message("La TV bloque le contrôle : Paramètres → Système → Paramètres système avancés → Contrôle par applications mobiles → Par défaut.") }
        guard (200..<300).contains(code) else { throw RemoteError.http(code) }
    }

    static func probe(_ host: String) async -> String? {
        guard let (code, body) = try? await LanHTTP.request("http://\(host):8060/query/device-info", timeout: 2.5),
              code == 200, body.contains("<device-info") else { return nil }
        for tag in ["user-device-name", "friendly-device-name", "model-name"] {
            if let r = body.range(of: "<\(tag)>"), let e = body.range(of: "</\(tag)>", range: r.upperBound..<body.endIndex) {
                let v = String(body[r.upperBound..<e.lowerBound]).trimmingCharacters(in: .whitespaces)
                if !v.isEmpty { return v }
            }
        }
        return "Roku TV"
    }
}
