import Foundation
import Network
import Security
import SwiftUI
import UIKit

enum TVKind: String, Codable { case fireTV, roku
    var label: String { self == .fireTV ? "Fire TV" : "Roku" }
}

struct SavedTV: Codable, Identifiable, Hashable {
    var id: String
    var name: String
    var host: String
    var kind: TVKind
}

/// Fire TV client tokens are credentials: stored in the Keychain, never in UserDefaults.
enum Keychain {
    static func set(_ value: String?, for key: String) {
        let base: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrAccount as String: key]
        SecItemDelete(base as CFDictionary)
        guard let value else { return }
        var add = base
        add[kSecValueData as String] = Data(value.utf8)
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(add as CFDictionary, nil)
    }

    static func get(_ key: String) -> String? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrAccount as String: key,
                                kSecReturnData as String: true, kSecMatchLimit as String: kSecMatchLimitOne]
        var out: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let d = out as? Data else { return nil }
        return String(data: d, encoding: .utf8)
    }
}

@MainActor
final class Store: ObservableObject {
    @Published var tvs: [SavedTV] { didSet { save() } }
    @Published var currentId: String? { didSet { UserDefaults.standard.set(currentId, forKey: "current") } }
    @Published var catTabby: String { didSet { UserDefaults.standard.set(catTabby, forKey: "catTabby") } }
    @Published var catBlack: String { didSet { UserDefaults.standard.set(catBlack, forKey: "catBlack") } }
    @Published var haptics: Bool { didSet { UserDefaults.standard.set(haptics, forKey: "haptics") } }

    init() {
        let data = UserDefaults.standard.data(forKey: "tvs")
        tvs = data.flatMap { try? JSONDecoder().decode([SavedTV].self, from: $0) } ?? []
        currentId = UserDefaults.standard.string(forKey: "current")
        catTabby = UserDefaults.standard.string(forKey: "catTabby") ?? "Ma tigrée"
        catBlack = UserDefaults.standard.string(forKey: "catBlack") ?? "Mon chat noir"
        haptics = UserDefaults.standard.object(forKey: "haptics") as? Bool ?? true
    }

    var current: SavedTV? { tvs.first { $0.id == currentId } ?? tvs.first }

    private func save() {
        UserDefaults.standard.set(try? JSONEncoder().encode(tvs), forKey: "tvs")
    }

    func add(_ tv: SavedTV, token: String? = nil) {
        tvs.removeAll { $0.id == tv.id || $0.host == tv.host }
        tvs.insert(tv, at: 0)
        if let token { Keychain.set(token, for: tv.id) }
        currentId = tv.id
    }

    func remove(_ tv: SavedTV) {
        tvs.removeAll { $0.id == tv.id }
        Keychain.set(nil, for: tv.id)
        if currentId == tv.id { currentId = tvs.first?.id }
    }

    func rename(_ tv: SavedTV, to name: String) {
        guard let i = tvs.firstIndex(of: tv), !name.trimmingCharacters(in: .whitespaces).isEmpty else { return }
        tvs[i].name = name
    }

    func tap() {
        guard haptics else { return }
        UIImpactFeedbackGenerator(style: .soft).impactOccurred()
    }
}

struct FoundTV: Identifiable, Hashable {
    var id: String { host }
    let host: String
    let name: String
    let kind: TVKind
}

/// Finds Fire TVs with Bonjour (_amzn-wplay._tcp) and checks manual IPs for Fire TV or Roku.
@MainActor
final class Discovery: ObservableObject {
    @Published var found: [FoundTV] = []
    @Published var searching = false
    private var browser: NWBrowser?

    func start() {
        stop()
        found = []
        searching = true
        let b = NWBrowser(for: .bonjourWithTXTRecord(type: "_amzn-wplay._tcp", domain: nil), using: .tcp)
        b.browseResultsChangedHandler = { [weak self] results, _ in
            for r in results {
                var name = "Fire TV"
                if case let .bonjour(txt) = r.metadata, let n = txt["n"], !n.isEmpty { name = n }
                Self.resolve(r.endpoint) { host in
                    guard let host else { return }
                    Task { @MainActor in await self?.addIfCompatible(host: host, fallbackName: name) }
                }
            }
        }
        b.start(queue: .main)
        browser = b
        Task { try? await Task.sleep(nanoseconds: 10_000_000_000); self.searching = false }
    }

    func stop() { browser?.cancel(); browser = nil; searching = false }

    /// Opens a short TCP connection to learn the IPv4 address behind a Bonjour endpoint.
    nonisolated static func resolve(_ endpoint: NWEndpoint, done: @escaping (String?) -> Void) {
        let params = NWParameters.tcp
        if let ip = params.defaultProtocolStack.internetProtocol as? NWProtocolIP.Options { ip.version = .v4 }
        let c = NWConnection(to: endpoint, using: params)
        var finished = false
        c.stateUpdateHandler = { state in
            guard !finished else { return }
            switch state {
            case .ready:
                finished = true
                if case let .hostPort(host, _) = c.currentPath?.remoteEndpoint {
                    done("\(host)".components(separatedBy: "%").first)
                } else { done(nil) }
                c.cancel()
            case .failed, .cancelled:
                finished = true; done(nil)
            default: break
            }
        }
        c.start(queue: .global())
        DispatchQueue.global().asyncAfter(deadline: .now() + 5) { if !finished { finished = true; done(nil); c.cancel() } }
    }

    func addIfCompatible(host: String, fallbackName: String) async {
        guard !found.contains(where: { $0.host == host }) else { return }
        if await FireTVClient.probe(host) {
            found.append(FoundTV(host: host, name: fallbackName, kind: .fireTV))
        } else if let n = await RokuClient.probe(host) {
            found.append(FoundTV(host: host, name: n, kind: .roku))
        }
    }

    /// Manual IP: returns nil and a reason when nothing compatible answers.
    func check(ip: String) async -> String? {
        let parts = ip.split(separator: ".")
        guard parts.count == 4, parts.allSatisfy({ Int($0).map { (0...255).contains($0) } ?? false }) else {
            return "Adresse IP invalide (exemple : 192.168.1.42)."
        }
        await addIfCompatible(host: ip, fallbackName: "TV (\(ip))")
        return found.contains(where: { $0.host == ip }) ? nil
            : "Aucune Fire TV ni Roku ne répond à cette adresse. Vérifie que la TV est allumée et sur le même Wi-Fi."
    }
}

enum Status: Equatable {
    case idle, connecting, connected, failed(String), needsPairing
}

/// Sends commands to the current TV and reports a verified connection state.
@MainActor
final class Remote: ObservableObject {
    @Published var status: Status = .idle
    @Published var toast: String?
    private var fire: FireTVClient?
    private var roku: RokuClient?
    private(set) var tv: SavedTV?

    func connect(_ tv: SavedTV?) {
        self.tv = tv
        fire = nil; roku = nil
        guard let tv else { status = .idle; return }
        status = .connecting
        Task {
            do {
                switch tv.kind {
                case .fireTV:
                    guard let token = Keychain.get(tv.id) else { status = .needsPairing; return }
                    let c = FireTVClient(host: tv.host, token: token)
                    try await c.connect()
                    fire = c
                case .roku:
                    guard await RokuClient.probe(tv.host) != nil else { throw RemoteError.asleep }
                    roku = RokuClient(host: tv.host)
                }
                status = .connected
            } catch RemoteError.notPaired {
                status = .needsPairing
            } catch {
                status = .failed(error.localizedDescription)
            }
        }
    }

    func press(_ key: RemoteKey) {
        Task {
            do {
                if let fire { try await fire.press(key) } else if let roku { try await roku.press(key) } else { return }
            } catch RemoteError.notPaired { status = .needsPairing } catch { show(error) }
        }
    }

    func type(_ text: String) {
        Task {
            do {
                if let fire { try await fire.type(text) } else if let roku { try await roku.type(text) }
                show(message: "Texte envoyé 💌")
            } catch { show(error) }
        }
    }

    private func show(_ error: Error) { show(message: error.localizedDescription) }

    private func show(message: String) {
        toast = message
        Task { try? await Task.sleep(nanoseconds: 2_500_000_000); if toast == message { toast = nil } }
    }
}
