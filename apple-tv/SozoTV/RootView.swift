import SwiftUI

struct RootView: View {
    @EnvironmentObject private var session: SessionStore
    @AppStorage(AppLanguage.key) private var language = ""

    var body: some View {
        // Keep a concrete root container while sign-in replaces the focused TV screen.
        ZStack {
            if session.token == nil {
                DeviceLinkView()
            } else if session.activeProfile == nil || session.profiles.count > 1 && !chosenThisRun {
                ProfilePickerView { chosenThisRun = true }
            } else {
                // A household of one was never asked; a second profile made from here is no reason to ask now.
                HomeView().id("\(session.activeProfile?.id ?? "")|\(language)").onAppear { chosenThisRun = true }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background { SozoBackdrop() }
        .task(id: session.token != nil) {
            if session.token != nil && session.profiles.isEmpty { await session.loadProfiles() }
            if session.token == nil { chosenThisRun = false }
        }
    }

    @State private var chosenThisRun = false
}

struct DeviceLinkView: View {
    @EnvironmentObject private var session: SessionStore
    @State private var code: DeviceCode?
    @State private var message = localized("Getting a sign-in code…")
    @State private var expiresAt: Date?
    @State private var loading = true
    @State private var attempt = 0
    var body: some View {
        HStack(spacing: 100) {
            VStack(alignment: .leading, spacing: 28) {
                Text(verbatim: "SOZO").font(.system(size: 50, weight: .black)).foregroundStyle(SozoTheme.accent)
                Text("Sign in with your phone").font(.system(size: 52, weight: .bold)).lineLimit(3)
                if session.signInEnded {
                    Label("This Apple TV was signed out. Please sign in again.", systemImage: "exclamationmark.circle")
                        .font(.system(size: 27, weight: .semibold)).fixedSize(horizontal: false, vertical: true).accessibilityIdentifier("signin.ended")
                } else { Text("Your space, on the big screen.").font(.system(size: 27)).foregroundStyle(.secondary) }
                if let error = session.error { Text(error).font(.system(size: 22)).foregroundStyle(.red).fixedSize(horizontal: false, vertical: true) }
                VStack(alignment: .leading, spacing: 22) {
                    signInStep("1", "Scan the QR code with your phone")
                    signInStep("2", "Approve this Apple TV in Sozo")
                    signInStep("3", "Choose a profile and start watching")
                }.padding(.top, 10)
                Text("You can also open sozo.azamov.me/link and enter the code.")
                    .font(.system(size: 22)).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }.frame(width: 570, alignment: .leading)
            VStack(spacing: 26) {
                if let code {
                    QRImage(text: "https://sozo.azamov.me/link/\(code.userCode)")
                        .frame(width: 280, height: 280).padding(14).background(.white, in: RoundedRectangle(cornerRadius: 22))
                    Text(verbatim: code.userCode).font(.system(size: 38, weight: .bold, design: .monospaced))
                        .accessibilityLabel("Sign-in code \(code.userCode)")
                    Label("Waiting for approval", systemImage: "iphone.and.arrow.forward").font(.system(size: 22)).foregroundStyle(.secondary)
                    if let expiresAt {
                        TimelineView(.periodic(from: .now, by: 1)) { clock in
                            let remaining = max(0, Int(expiresAt.timeIntervalSince(clock.date)))
                            Text("Code expires in \(remaining / 60):\(String(format: "%02d", remaining % 60))")
                                .font(.system(size: 19, design: .monospaced)).foregroundStyle(.secondary)
                        }
                    }
                } else {
                    Image(systemName: loading ? "iphone.and.arrow.forward" : "exclamationmark.circle")
                        .font(.system(size: 48, weight: .light)).foregroundStyle(.secondary)
                    if loading { ProgressView() }
                    Text(message).font(.system(size: 24)).multilineTextAlignment(.center)
                        .accessibilityIdentifier("signin.status")
                }
                Button { attempt += 1 } label: {
                    SozoActionLabel(title: code == nil ? "Try again" : "Get a new code", symbol: "arrow.clockwise")
                }.buttonStyle(SozoProfileButtonStyle()).disabled(loading).accessibilityIdentifier("signin.retry")
            }.frame(width: 380).frame(minHeight: 510).padding(40).sozoContentSurface(cornerRadius: 36)
        }.padding(70).task(id: attempt) { await start() }
    }
    private func signInStep(_ number: String, _ text: LocalizedStringKey) -> some View {
        HStack(spacing: 18) {
            Text(verbatim: number).font(.system(size: 21, weight: .semibold)).frame(width: 38, height: 38)
                .background(.white.opacity(0.1), in: Circle())
            Text(text).font(.system(size: 24)).fixedSize(horizontal: false, vertical: true)
        }
    }
    private func start() async {
        code = nil; expiresAt = nil; loading = true; message = localized("Getting a sign-in code…")
        defer { loading = false }
        do {
            let value = try await session.createDeviceCode()
            try Task.checkCancellation()
            let deadline = Date().addingTimeInterval(TimeInterval(max(1, value.expiresIn)))
            code = value; expiresAt = deadline; loading = false
            var failures = 0, retryAfter: TimeInterval?
            while deadline.timeIntervalSinceNow > 0 {
                let wait = DeviceLinkPolling.delay(interval: value.interval, failures: failures, retryAfter: retryAfter)
                try await Task.sleep(for: .seconds(min(wait, max(1, deadline.timeIntervalSinceNow))))
                let result: DeviceToken
                do { result = try await session.pollDeviceToken(value.deviceCode) }
                catch where DeviceLinkPolling.isTransient(error) && !Task.isCancelled {
                    failures += 1; retryAfter = (error as? APIError)?.retryAfter
                    continue
                }
                failures = 0; retryAfter = nil
                try Task.checkCancellation()
                if result.accessToken != nil { try await session.accept(result); return }
                if result.status == "expired" { break }
            }
            code = nil; message = localized("This code has expired. Get a new code to continue.")
        } catch is CancellationError {} catch {
            guard !Task.isCancelled else { return }
            code = nil
            let status = (error as? APIError)?.statusCode
            message = status == 404 || status == 410 ? localized("This code is no longer valid. Get a new code to continue.") : error.localizedDescription
        }
    }
}

private struct QRImage: View {
    let image: CGImage?
    init(text: String) {
        let context = CIContext()
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        if let output = filter.outputImage {
            let scaled = output.transformed(by: .init(scaleX: 10, y: 10))
            image = context.createCGImage(scaled, from: scaled.extent)
        } else { image = nil }
    }
    var body: some View {
        if let image { Image(decorative: image, scale: 1).resizable().interpolation(.none) }
        else { Color.white }
    }
}

import CoreImage
import CoreImage.CIFilterBuiltins
