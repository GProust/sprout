import CoreImage.CIFilterBuiltins
import LocalAuthentication
import SproutKit
import SwiftUI

/// Asks the phone to recognise its owner before an invitation leaves it — Face ID
/// or Touch ID where one is set up, or the phone's own passcode (ADR-0022).
///
/// A phone with no passcode at all has no owner to recognise, so nothing is asked.
enum OwnerCheck {
    static func confirm() async -> Bool {
        let context = LAContext()
        var error: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &error) else {
            return error?.code == LAError.passcodeNotSet.rawValue
        }
        return (try? await context.evaluatePolicy(
            .deviceOwnerAuthentication,
            localizedReason: Str.t("sync_unlock_reason")
        )) ?? false
    }
}

/// An invitation QR code on its way to the screen.
struct InvitationQr: Identifiable {
    let text: String
    var id: String { text }
}

/// The invitation as a QR code, on the phone that invites (ADR-0022). From
/// `ui/sync/InvitationQr.kt`.
///
/// What is on screen is the household's key, so it is on screen for as short a
/// time as possible: hidden the moment Sprout is not the active app, which keeps
/// it out of the app switcher's picture, gone when Sprout goes to the background,
/// and gone when the code has expired. iOS has no way to refuse a screenshot, so
/// that is the one thing Android does here that this does not.
struct InvitationQrSheet: View {
    let qr: InvitationQr
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: Spacing.snug) {
                    Text(Str.t("sync_qr_title"))
                        .font(.headline)
                        .multilineTextAlignment(.center)
                    code
                    Text(Str.t("sync_qr_body"))
                        .font(.callout)
                        .foregroundStyle(SproutColor.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                }
                .padding()
            }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(Str.t("sync_qr_done")) { dismiss() }
                }
            }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background { dismiss() }
        }
        .task {
            try? await Task.sleep(for: .milliseconds(SyncInvitation.qrValidForMs))
            if !Task.isCancelled { dismiss() }
        }
    }

    /// Black on white whatever the theme: a reader expects dark modules on a
    /// light ground, with a light margin all round.
    private var code: some View {
        ZStack {
            Color.white
            if scenePhase == .active, let image = Self.draw(qr.text) {
                Image(decorative: image, scale: 1)
                    .interpolation(.none)
                    .resizable()
                    .padding(20)
            }
        }
        .aspectRatio(1, contentMode: .fit)
        .frame(maxWidth: 340)
        .accessibilityElement()
        .accessibilityLabel(Str.t("sync_qr_description"))
    }

    private static func draw(_ text: String) -> CGImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }
        return CIContext().createCGImage(output, from: output.extent)
    }
}
