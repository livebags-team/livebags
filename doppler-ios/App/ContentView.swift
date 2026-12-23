import LiveBagsCore
import SwiftUI

private let indigo = Color(red: 0.36, green: 0.36, blue: 0.90)

struct ContentView: View {
    @EnvironmentObject var m: Model
    @State private var token = ""
    @State private var usd = 10.0

    var body: some View {
        NavigationStack {
            List {
                Section("LiveBags wallet") {
                    if let a = m.address {
                        Text(a).font(.system(.footnote, design: .monospaced)).textSelection(.enabled)
                        Text(String(format: "%.6f ETH on Base", Dec.amount(m.ethWei, decimals: 18)))
                        TextField("Main wallet for sale proceeds (0x…)", text: $m.payout).font(.system(.footnote, design: .monospaced))
                            .textInputAutocapitalization(.never).autocorrectionDisabled()
                        Button("Save main wallet") { m.savePayout() }
                        Toggle("Face ID to sell from the lock screen", isOn: Binding(get: { m.faceID }, set: { m.setFaceID($0) }))
                    } else {
                        Text("A Base wallet that lives only on this iPhone, so Bagsy on your lock screen can sell a bag without unlocking.")
                            .font(.footnote).foregroundStyle(.secondary)
                        Button("Make my LiveBags wallet") { m.makeWallet() }.tint(indigo)
                    }
                }
                Section("Open a bag") {
                    TextField("Doppler token address (0x…)", text: $token).font(.system(.footnote, design: .monospaced))
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    Stepper(String(format: "$%.0f", usd), value: $usd, in: 5...500, step: 5)
                    Button("Paper bag ($100)") { m.paperBag(token) }.disabled(!Evm.isAddress(token))
                    Button(String(format: "Buy $%.0f with ETH", usd)) { m.buy(token, usd: usd) }.disabled(!Evm.isAddress(token) || m.address == nil)
                    ForEach(m.recent, id: \.address) { r in
                        Button { token = r.address } label: { Text("New on Doppler: $\(r.symbol ?? "?")").font(.footnote) }
                    }
                }
                Section("Bags") {
                    ForEach(m.bags) { b in
                        let p = b.closedPriceUsd ?? b.lastPriceUsd ?? b.entryPriceUsd
                        HStack {
                            Text("$" + b.symbol).bold()
                            Text(b.paper ? "Paper" : "Wallet").font(.caption).foregroundStyle(.secondary)
                            Spacer()
                            Text(String(format: "%+.2f%%", b.pnlPct(p))).foregroundStyle(b.pnlPct(p) >= 0 ? .green : .red)
                            if b.closed { Text("closed").font(.caption).foregroundStyle(.secondary) }
                        }
                    }
                }
                if let msg = m.message { Section { Text(msg).font(.footnote) } }
            }
            .navigationTitle("LiveBags")
            .onAppear { m.refresh() }
        }
        .tint(indigo)
    }
}
