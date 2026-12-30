import SproutKit
import SwiftUI
import UIKit
import UniformTypeIdentifiers

/// An invitation file and the code that opens it. The two leave the phone by
/// different ways, so the screen keeps them apart (ADR-0023).
struct InvitationFile: Identifiable {
    let url: URL
    let code: String
    var id: String { code }
}

/// The code that opens an invitation file, and the button that sends the file.
/// From `ui/sync/InvitationFile.kt`.
///
/// Unlike the QR code it stays while Sprout is in the background: sending the
/// file and then the code means leaving for two other apps in turn. Only *Done*
/// closes it, never a swipe, because the code is not shown again. The code is
/// hidden while Sprout is not the active app, which keeps it out of the app
/// switcher's picture.
struct InvitationFileSheet: View {
    let file: InvitationFile
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @State private var sending = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: Spacing.snug) {
                    Text(Str.t("sync_file_title"))
                        .font(.headline)
                        .multilineTextAlignment(.center)
                    Text(InvitationCode.grouped(file.code))
                        .font(.title2.monospaced().weight(.semibold))
                        .multilineTextAlignment(.center)
                        .opacity(scenePhase == .active ? 1 : 0)
                        // Letter by letter to VoiceOver, not as four odd words.
                        .accessibilityLabel(file.code.map { String($0) }.joined(separator: " "))
                    Text(Str.t("sync_file_body"))
                        .font(.callout)
                        .foregroundStyle(SproutColor.onSurfaceVariant)
                        .multilineTextAlignment(.center)
                    Button(Str.t("sync_file_send")) { sending = true }
                        .buttonStyle(.borderedProminent)
                        .accessibilityIdentifier("sync-file-send")
                    Button(Str.t("sync_file_copy")) { copy() }
                        .buttonStyle(.bordered)
                }
                .padding()
            }
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(Str.t("sync_qr_done")) { dismiss() }
                }
            }
        }
        .interactiveDismissDisabled()
        .sheet(isPresented: $sending) {
            ShareSheet(url: file.url, subject: Str.t("sync_share_invitation_subject"))
        }
    }

    /// Kept to this phone and for ten minutes, rather than handed to every device
    /// that shares its clipboard.
    private func copy() {
        UIPasteboard.general.setItems(
            [[UTType.utf8PlainText.identifier: InvitationCode.grouped(file.code)]],
            options: [.localOnly: true, .expirationDate: Date().addingTimeInterval(600)]
        )
    }
}

/// Asks for the code of an invitation file that was just opened.
struct AskCodeSheet: View {
    let model: SyncViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var typed = ""

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(Str.t("sync_file_ask_field"), text: $typed)
                        .font(.body.monospaced())
                        .textInputAutocapitalization(.characters)
                        .autocorrectionDisabled()
                        .submitLabel(.go)
                        .onSubmit { open() }
                        .accessibilityIdentifier("sync-file-code")
                } footer: {
                    Text(Str.t("sync_file_ask_body"))
                }
                if model.wrongCode {
                    Section {
                        Label(Str.t("sync_file_ask_wrong"), systemImage: "exclamationmark.circle")
                    }
                }
                if model.busy {
                    Section { ProgressView().frame(maxWidth: .infinity) }
                }
            }
            .sproutStyle()
            .navigationTitle(Str.t("sync_file_ask_title"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(Str.t("action_cancel")) { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(Str.t("sync_file_ask_open")) { open() }
                        .disabled(model.busy || typed.isEmpty)
                }
            }
        }
        .interactiveDismissDisabled()
    }

    private func open() {
        Task { await model.unlockInvitation(typed) }
    }
}
