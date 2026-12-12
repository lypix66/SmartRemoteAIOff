import SwiftUI

// MARK: - Theme

enum Theme {
    static let pink = Color(red: 1.0, green: 0.56, blue: 0.72)
    static let hotPink = Color(red: 1.0, green: 0.41, blue: 0.63)
    static let lavender = Color(red: 0.78, green: 0.71, blue: 1.0)
    static let cream = Color(red: 1.0, green: 0.96, blue: 0.98)
    static let plum = Color(red: 0.29, green: 0.13, blue: 0.25)
    static let background = LinearGradient(colors: [Color(red: 1, green: 0.88, blue: 0.93), Color(red: 0.89, green: 0.85, blue: 1)],
                                           startPoint: .topLeading, endPoint: .bottomTrailing)
    static let button = LinearGradient(colors: [.white, Color(red: 1, green: 0.93, blue: 0.96)], startPoint: .top, endPoint: .bottom)
    static let accent = LinearGradient(colors: [hotPink, lavender], startPoint: .topLeading, endPoint: .bottomTrailing)
}

/// Two triangular cat ears, drawn above a round shape.
struct CatEars: Shape {
    func path(in r: CGRect) -> Path {
        var p = Path()
        let w = r.width, h = r.height
        p.move(to: CGPoint(x: w * 0.12, y: h)); p.addLine(to: CGPoint(x: w * 0.22, y: 0)); p.addLine(to: CGPoint(x: w * 0.40, y: h * 0.75)); p.closeSubpath()
        p.move(to: CGPoint(x: w * 0.88, y: h)); p.addLine(to: CGPoint(x: w * 0.78, y: 0)); p.addLine(to: CGPoint(x: w * 0.60, y: h * 0.75)); p.closeSubpath()
        return p
    }
}

struct CatAvatar: View {
    let image: String
    var size: CGFloat = 54
    var body: some View {
        Image(image).resizable().scaledToFill().frame(width: size, height: size).clipShape(Circle())
            .overlay(Circle().stroke(.white, lineWidth: 3)).shadow(color: Theme.hotPink.opacity(0.3), radius: 6)
    }
}

struct KeyButton<Label: View>: View {
    @EnvironmentObject var store: Store
    var height: CGFloat = 58
    var repeats = false
    let action: () -> Void
    @ViewBuilder let label: () -> Label
    @State private var pressed = false
    @State private var timer: Timer?

    var body: some View {
        label()
            .font(.title3.weight(.semibold)).foregroundStyle(Theme.plum)
            .frame(maxWidth: .infinity, minHeight: height)
            .background(Theme.button, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).stroke(pressed ? Theme.hotPink : Theme.pink.opacity(0.35), lineWidth: 2))
            .shadow(color: Theme.hotPink.opacity(0.18), radius: 8, y: 4)
            .scaleEffect(pressed ? 0.93 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.55), value: pressed)
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { _ in
                    guard !pressed else { return }
                    pressed = true; store.tap(); action()
                    if repeats {
                        timer = Timer.scheduledTimer(withTimeInterval: 0.45, repeats: false) { _ in
                            timer = Timer.scheduledTimer(withTimeInterval: 0.22, repeats: true) { _ in action() }
                        }
                    }
                }
                .onEnded { _ in pressed = false; timer?.invalidate(); timer = nil })
    }
}

// MARK: - Root

struct ContentView: View {
    @EnvironmentObject var store: Store
    @StateObject private var remote = Remote()
    @State private var showDevices = false
    @State private var showSettings = false
    @State private var pairing: SavedTV?

    var body: some View {
        ZStack {
            Theme.background.ignoresSafeArea()
            if store.tvs.isEmpty {
                DiscoveryView { tv in pairing = tv }
            } else {
                RemoteView(remote: remote, onDevices: { showDevices = true }, onSettings: { showSettings = true },
                           onPair: { if let tv = store.current { pairing = tv } })
            }
        }
        .tint(Theme.hotPink)
        .onAppear { remote.connect(store.current) }
        .onChange(of: store.currentId) { _ in remote.connect(store.current) }
        .sheet(isPresented: $showDevices) { DevicesView(onPair: { tv in showDevices = false; pairing = tv }).environmentObject(store) }
        .sheet(isPresented: $showSettings) { SettingsView().environmentObject(store) }
        .sheet(item: $pairing) { tv in
            PairingView(tv: tv) { token in
                store.add(tv, token: token)
                pairing = nil
                remote.connect(store.current)
            }.environmentObject(store)
        }
    }
}

// MARK: - Remote

private enum Pad: String, CaseIterable { case remote = "Télécommande", touch = "Touchpad", keyboard = "Clavier" }

struct RemoteView: View {
    @EnvironmentObject var store: Store
    @ObservedObject var remote: Remote
    let onDevices: () -> Void
    let onSettings: () -> Void
    let onPair: () -> Void
    @State private var pad: Pad = .remote

    var body: some View {
        VStack(spacing: 14) {
            header
            statusBanner
            Picker("", selection: $pad) { ForEach(Pad.allCases, id: \.self) { Text($0.rawValue) } }.pickerStyle(.segmented)
            switch pad {
            case .remote: RemotePad(remote: remote)
            case .touch: TouchPad(remote: remote)
            case .keyboard: KeyboardPad(remote: remote)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 18)
        .overlay(alignment: .bottom) {
            if let t = remote.toast {
                Text(t).font(.callout).foregroundStyle(.white).padding(12)
                    .background(Theme.plum.opacity(0.9), in: Capsule()).padding(.bottom, 20)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.easeInOut, value: remote.toast)
    }

    private var header: some View {
        HStack(spacing: -12) {
            CatAvatar(image: "CatTabby")
            CatAvatar(image: "CatBlack")
            VStack(alignment: .leading, spacing: 2) {
                Text(store.current?.name ?? "Ma TV").font(.title3.bold()).foregroundStyle(Theme.plum).lineLimit(1)
                Text(statusText).font(.caption).foregroundStyle(Theme.plum.opacity(0.7))
            }.padding(.leading, 22)
            Spacer()
            Button(action: onDevices) { Image(systemName: "tv").font(.title3) }
            Button(action: onSettings) { Image(systemName: "gearshape").font(.title3) }.padding(.leading, 12)
        }.padding(.top, 8)
    }

    private var statusText: String {
        switch remote.status {
        case .idle: return "Pas connectée"
        case .connecting: return "\(store.catTabby) cherche la TV… 🐾"
        case .connected: return "Connectée · \(store.catBlack) monte la garde 🖤"
        case .failed: return "Déconnectée"
        case .needsPairing: return "Appairage nécessaire"
        }
    }

    @ViewBuilder private var statusBanner: some View {
        switch remote.status {
        case .failed(let m):
            VStack(spacing: 8) {
                Text("😿 " + m).font(.callout).foregroundStyle(Theme.plum).multilineTextAlignment(.center)
                Button("Réessayer") { remote.connect(store.current) }.buttonStyle(.borderedProminent)
            }.padding().frame(maxWidth: .infinity).background(.white.opacity(0.7), in: RoundedRectangle(cornerRadius: 20))
        case .needsPairing:
            VStack(spacing: 8) {
                Text("La TV doit reconnaître ce téléphone (code à 4 chiffres).").font(.callout).foregroundStyle(Theme.plum)
                Button("Appairer") { onPair() }.buttonStyle(.borderedProminent)
            }.padding().frame(maxWidth: .infinity).background(.white.opacity(0.7), in: RoundedRectangle(cornerRadius: 20))
        default: EmptyView()
        }
    }
}

struct RemotePad: View {
    @ObservedObject var remote: Remote
    var body: some View {
        ScrollView(showsIndicators: false) {
            VStack(spacing: 14) {
                HStack(spacing: 12) {
                    KeyButton(height: 50, action: { remote.press(.power) }) { Image(systemName: "power").foregroundStyle(Theme.hotPink) }
                    KeyButton(height: 50, action: { remote.press(.menu) }) { Image(systemName: "line.3.horizontal") }
                }
                dpad
                HStack(spacing: 12) {
                    KeyButton(action: { remote.press(.back) }) { Image(systemName: "arrow.uturn.backward") }
                    KeyButton(action: { remote.press(.home) }) { Image(systemName: "house.fill") }
                    KeyButton(action: { remote.press(.mute) }) { Image(systemName: "speaker.slash.fill") }
                }
                HStack(spacing: 12) {
                    KeyButton(action: { remote.press(.rewind) }) { Image(systemName: "backward.fill") }
                    KeyButton(action: { remote.press(.playPause) }) { Image(systemName: "playpause.fill").foregroundStyle(Theme.hotPink) }
                    KeyButton(action: { remote.press(.forward) }) { Image(systemName: "forward.fill") }
                }
                HStack(spacing: 12) {
                    KeyButton(repeats: true, action: { remote.press(.volumeDown) }) { Image(systemName: "speaker.wave.1.fill") }
                    KeyButton(repeats: true, action: { remote.press(.volumeUp) }) { Image(systemName: "speaker.wave.3.fill") }
                }
            }.padding(.vertical, 6)
        }
    }

    private var dpad: some View {
        ZStack {
            CatEars().fill(Theme.button).frame(width: 250, height: 70).offset(y: -128)
                .overlay(CatEars().stroke(Theme.pink.opacity(0.4), lineWidth: 2).frame(width: 250, height: 70).offset(y: -128))
            Circle().fill(Theme.button).frame(width: 250, height: 250)
                .overlay(Circle().stroke(Theme.pink.opacity(0.35), lineWidth: 2))
                .shadow(color: Theme.hotPink.opacity(0.25), radius: 16, y: 6)
            VStack { arrow("chevron.up", .up); Spacer(); arrow("chevron.down", .down) }.frame(height: 230)
            HStack { arrow("chevron.left", .left); Spacer(); arrow("chevron.right", .right) }.frame(width: 230)
            KeyButton(height: 96, action: { remote.press(.ok) }) {
                Image(systemName: "pawprint.fill").font(.system(size: 34)).foregroundStyle(.white)
            }
            .frame(width: 96)
            .background(Theme.accent, in: Circle())
            .clipShape(Circle())
        }
        .frame(height: 300)
        .padding(.top, 30)
    }

    private func arrow(_ icon: String, _ key: RemoteKey) -> some View {
        KeyButton(height: 64, repeats: true, action: { remote.press(key) }) { Image(systemName: icon).font(.title.bold()) }
            .frame(width: 64)
            .clipShape(Circle())
    }
}

/// Swipes become arrow presses (the TV protocols have no pointer). Tap = OK, long press = Back.
struct TouchPad: View {
    @EnvironmentObject var store: Store
    @ObservedObject var remote: Remote
    @State private var last: CGSize = .zero
    @State private var moved = false
    @State private var paw: CGPoint?

    var body: some View {
        VStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 32, style: .continuous).fill(.white.opacity(0.75))
                    .overlay(RoundedRectangle(cornerRadius: 32).stroke(Theme.pink.opacity(0.4), lineWidth: 2))
                VStack(spacing: 8) {
                    Image(systemName: "pawprint").font(.system(size: 40)).foregroundStyle(Theme.pink)
                    Text("Glisse pour naviguer · touche pour OK").font(.callout).foregroundStyle(Theme.plum.opacity(0.7))
                    Text("Appui long : retour").font(.caption).foregroundStyle(Theme.plum.opacity(0.5))
                }
                if let paw { Image(systemName: "pawprint.fill").foregroundStyle(Theme.hotPink.opacity(0.6)).position(paw) }
            }
            .contentShape(Rectangle())
            .gesture(DragGesture(minimumDistance: 0)
                .onChanged { v in
                    paw = v.location
                    let dx = v.translation.width - last.width, dy = v.translation.height - last.height
                    let step: CGFloat = 45
                    if abs(dx) >= step || abs(dy) >= step {
                        moved = true; store.tap()
                        if abs(dx) > abs(dy) { remote.press(dx > 0 ? .right : .left) } else { remote.press(dy > 0 ? .down : .up) }
                        last = v.translation
                    }
                }
                .onEnded { _ in
                    if !moved { store.tap(); remote.press(.ok) }
                    moved = false; last = .zero; paw = nil
                })
            .simultaneousGesture(LongPressGesture(minimumDuration: 0.6).onEnded { _ in moved = true; store.tap(); remote.press(.back) })
            HStack(spacing: 12) {
                KeyButton(height: 52, action: { remote.press(.back) }) { Image(systemName: "arrow.uturn.backward") }
                KeyButton(height: 52, action: { remote.press(.home) }) { Image(systemName: "house.fill") }
                KeyButton(height: 52, action: { remote.press(.playPause) }) { Image(systemName: "playpause.fill") }
            }
        }
    }
}

struct KeyboardPad: View {
    @ObservedObject var remote: Remote
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        VStack(spacing: 14) {
            Text("Sélectionne d'abord une barre de recherche sur la TV, puis écris ici ✍️").font(.callout)
                .foregroundStyle(Theme.plum.opacity(0.8)).multilineTextAlignment(.center)
            TextField("Ta recherche…", text: $text)
                .padding(14).background(.white, in: RoundedRectangle(cornerRadius: 18))
                .focused($focused).submitLabel(.send).onSubmit(send)
            Button(action: send) {
                Label("Envoyer à la TV", systemImage: "paperplane.fill").font(.headline).foregroundStyle(.white)
                    .frame(maxWidth: .infinity, minHeight: 52).background(Theme.accent, in: RoundedRectangle(cornerRadius: 18))
            }.disabled(text.isEmpty)
            KeyButton(height: 52, action: { remote.press(.ok) }) { Label("Valider (OK)", systemImage: "pawprint.fill") }
        }
        .onAppear { focused = true }
    }

    private func send() { guard !text.isEmpty else { return }; remote.type(text); text = "" }
}

// MARK: - Discovery & devices

struct DiscoveryView: View {
    @EnvironmentObject var store: Store
    @StateObject private var discovery = Discovery()
    @State private var ip = ""
    @State private var error: String?
    let onPair: (SavedTV) -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 18) {
                HStack(spacing: -14) { CatAvatar(image: "CatTabby", size: 90); CatAvatar(image: "CatBlack", size: 90) }.padding(.top, 30)
                Text("Miaou Remote").font(.largeTitle.bold()).foregroundStyle(Theme.plum)
                Text("\(store.catTabby) et \(store.catBlack) cherchent ta TV sur le Wi-Fi…").multilineTextAlignment(.center).foregroundStyle(Theme.plum.opacity(0.75))
                if discovery.searching { ProgressView().tint(Theme.hotPink) }
                ForEach(discovery.found) { tv in
                    Button {
                        let saved = SavedTV(id: "\(tv.kind.rawValue):\(tv.host)", name: tv.name, host: tv.host, kind: tv.kind)
                        if tv.kind == .fireTV { onPair(saved) } else { store.add(saved) }
                    } label: {
                        HStack {
                            Image(systemName: "tv.fill").foregroundStyle(Theme.hotPink)
                            VStack(alignment: .leading) {
                                Text(tv.name).font(.headline).foregroundStyle(Theme.plum)
                                Text("\(tv.kind.label) · \(tv.host)").font(.caption).foregroundStyle(Theme.plum.opacity(0.6))
                            }
                            Spacer()
                            Image(systemName: "chevron.right").foregroundStyle(Theme.pink)
                        }.padding().background(.white.opacity(0.85), in: RoundedRectangle(cornerRadius: 20))
                    }
                }
                VStack(alignment: .leading, spacing: 8) {
                    Text("Ou ajoute-la avec son adresse IP").font(.subheadline.bold()).foregroundStyle(Theme.plum)
                    Text("Sur la TV : Paramètres → Réseau → ton Wi-Fi").font(.caption).foregroundStyle(Theme.plum.opacity(0.6))
                    HStack {
                        TextField("192.168.1.42", text: $ip).keyboardType(.decimalPad)
                            .padding(12).background(.white, in: RoundedRectangle(cornerRadius: 14))
                        Button("Vérifier") { Task { error = await discovery.check(ip: ip.trimmingCharacters(in: .whitespaces)) } }
                            .buttonStyle(.borderedProminent)
                    }
                    if let error { Text(error).font(.caption).foregroundStyle(.red) }
                }.padding().background(.white.opacity(0.6), in: RoundedRectangle(cornerRadius: 20))
                Button("Relancer la recherche") { discovery.start() }.padding(.bottom, 30)
            }.padding(.horizontal, 20)
        }
        .onAppear { discovery.start() }
        .onDisappear { discovery.stop() }
    }
}

struct DevicesView: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss
    @State private var adding = false
    @State private var renaming: SavedTV?
    @State private var newName = ""
    let onPair: (SavedTV) -> Void

    var body: some View {
        NavigationStack {
            List {
                ForEach(store.tvs) { tv in
                    Button { store.currentId = tv.id; dismiss() } label: {
                        HStack {
                            Image(systemName: tv.id == store.current?.id ? "pawprint.fill" : "tv").foregroundStyle(Theme.hotPink)
                            VStack(alignment: .leading) {
                                Text(tv.name).foregroundStyle(Theme.plum)
                                Text("\(tv.kind.label) · \(tv.host)").font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .swipeActions {
                        Button(role: .destructive) { store.remove(tv) } label: { Label("Supprimer", systemImage: "trash") }
                        Button { renaming = tv; newName = tv.name } label: { Label("Renommer", systemImage: "pencil") }.tint(Theme.lavender)
                        if tv.kind == .fireTV { Button { onPair(tv) } label: { Label("Appairer", systemImage: "key") }.tint(Theme.pink) }
                    }
                }
            }
            .navigationTitle("Mes TV")
            .toolbar { Button { adding = true } label: { Image(systemName: "plus") } }
            .sheet(isPresented: $adding) {
                ZStack { Theme.background.ignoresSafeArea(); DiscoveryView { tv in adding = false; onPair(tv) } }.environmentObject(store)
            }
            .alert("Renommer", isPresented: Binding(get: { renaming != nil }, set: { if !$0 { renaming = nil } })) {
                TextField("Nom", text: $newName)
                Button("OK") { if let r = renaming { store.rename(r, to: newName) }; renaming = nil }
                Button("Annuler", role: .cancel) { renaming = nil }
            }
        }
    }
}

struct PairingView: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss
    let tv: SavedTV
    let onPaired: (String) -> Void
    @State private var code = ""
    @State private var state = "Réveil de la TV et demande d'un code…"
    @State private var ready = false
    @State private var busy = false
    @FocusState private var focused: Bool

    var body: some View {
        ZStack {
            Theme.background.ignoresSafeArea()
            VStack(spacing: 20) {
                CatAvatar(image: "CatBlack", size: 100).padding(.top, 40)
                Text("Appairage").font(.title.bold()).foregroundStyle(Theme.plum)
                Text(tv.name).foregroundStyle(Theme.plum.opacity(0.7))
                Text(state).multilineTextAlignment(.center).foregroundStyle(Theme.plum).padding(.horizontal)
                if ready {
                    HStack(spacing: 12) {
                        ForEach(0..<4, id: \.self) { i in
                            let chars = Array(code)
                            Text(i < chars.count ? String(chars[i]) : "")
                                .font(.system(size: 34, weight: .bold, design: .rounded)).foregroundStyle(Theme.plum)
                                .frame(width: 58, height: 70).background(.white, in: RoundedRectangle(cornerRadius: 16))
                                .overlay(RoundedRectangle(cornerRadius: 16).stroke(i == code.count ? Theme.hotPink : Theme.pink.opacity(0.3), lineWidth: 2))
                        }
                    }
                    .overlay(TextField("", text: $code).keyboardType(.numberPad).focused($focused).opacity(0.02)
                        .onChange(of: code) { v in code = String(v.filter(\.isNumber).prefix(4)) })
                    .onTapGesture { focused = true }
                    Button {
                        Task { await verify() }
                    } label: {
                        Text(busy ? "Vérification…" : "Valider 🐾").font(.headline).foregroundStyle(.white)
                            .frame(maxWidth: .infinity, minHeight: 54).background(Theme.accent, in: RoundedRectangle(cornerRadius: 18))
                    }.disabled(code.count != 4 || busy).padding(.horizontal, 30)
                }
                Button("Nouveau code") { Task { await start() } }.padding(.top, 4)
                Spacer()
            }
        }
        .task { await start() }
    }

    private func start() async {
        ready = false; code = ""
        state = "Réveil de la TV et demande d'un code…"
        do {
            try await FireTVClient(host: tv.host, token: nil).displayPin(name: "Miaou Remote")
            state = "Tape le code à 4 chiffres affiché sur la TV"
            ready = true; focused = true
        } catch { state = "😿 " + error.localizedDescription }
    }

    private func verify() async {
        busy = true
        defer { busy = false }
        do { onPaired(try await FireTVClient(host: tv.host, token: nil).verifyPin(code)) } catch { state = "😿 " + error.localizedDescription; code = "" }
    }
}

struct SettingsView: View {
    @EnvironmentObject var store: Store
    var body: some View {
        NavigationStack {
            Form {
                Section("Les stars de l'app") {
                    HStack { CatAvatar(image: "CatTabby", size: 40); TextField("Prénom de la tigrée", text: $store.catTabby) }
                    HStack { CatAvatar(image: "CatBlack", size: 40); TextField("Prénom du chat noir", text: $store.catBlack) }
                }
                Section { Toggle("Vibrations", isOn: $store.haptics) }
                Section {
                    Text("Compatible Fire TV (y compris TCL Fire TV) et Roku. Rien n'est envoyé sur Internet : tout reste sur ton Wi-Fi.")
                        .font(.footnote).foregroundStyle(.secondary)
                }
            }
            .navigationTitle("Réglages")
        }
    }
}
