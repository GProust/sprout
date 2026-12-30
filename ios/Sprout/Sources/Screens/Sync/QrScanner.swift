@preconcurrency import AVFoundation
import SwiftUI
import UIKit

/// Finding the other phone's invitation QR code with the camera (ADR-0022).
///
/// The camera feeds iOS's own reader of codes and nothing else: no picture is
/// taken, kept or sent, and the camera stops with the sheet. iOS has no
/// counterpart to asking the camera app for one photo without a permission, which
/// is what Android does, so this is where the camera permission is asked for — on
/// the first tap on *Scan*, and never before.
struct QrScannerSheet: View {
    /// Called once, with the text of the first QR code seen.
    let onRead: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            QrScannerView(onRead: onRead)
                .ignoresSafeArea(edges: .bottom)
                .safeAreaInset(edge: .top) {
                    Text(Str.t("sync_qr_scan_aim"))
                        .font(.callout)
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding()
                        .background(.regularMaterial)
                }
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(Str.t("action_cancel")) { dismiss() }
                    }
                }
        }
    }
}

enum QrCamera {
    /// Whether there is a camera Sprout may use, asking the first time.
    static func isAvailable() async -> Bool {
        guard AVCaptureDevice.default(for: .video) != nil else { return false }
        return await AVCaptureDevice.requestAccess(for: .video)
    }
}

private struct QrScannerView: UIViewControllerRepresentable {
    let onRead: (String) -> Void

    func makeUIViewController(context: Context) -> QrScannerController {
        QrScannerController(onRead: onRead)
    }

    func updateUIViewController(_ controller: QrScannerController, context: Context) {}
}

private final class QrScannerController: UIViewController, AVCaptureMetadataOutputObjectsDelegate {

    private let session = AVCaptureSession()
    /// Starting and stopping a session blocks, so neither happens on the main
    /// thread.
    private let queue = DispatchQueue(label: "sprout.qr-scanner")
    private var preview: AVCaptureVideoPreviewLayer?
    private var onRead: ((String) -> Void)?

    init(onRead: @escaping (String) -> Void) {
        self.onRead = onRead
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not used") }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        let output = AVCaptureMetadataOutput()
        guard let camera = AVCaptureDevice.default(for: .video),
              let input = try? AVCaptureDeviceInput(device: camera),
              session.canAddInput(input), session.canAddOutput(output)
        else { return }
        session.addInput(input)
        session.addOutput(output)
        output.setMetadataObjectsDelegate(self, queue: .main)
        output.metadataObjectTypes = [.qr]

        let layer = AVCaptureVideoPreviewLayer(session: session)
        layer.videoGravity = .resizeAspectFill
        view.layer.addSublayer(layer)
        preview = layer
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        preview?.frame = view.bounds
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        let session = self.session
        queue.async { session.startRunning() }
    }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        let session = self.session
        queue.async { session.stopRunning() }
    }

    nonisolated func metadataOutput(
        _ output: AVCaptureMetadataOutput,
        didOutput metadataObjects: [AVMetadataObject],
        from connection: AVCaptureConnection
    ) {
        let text = metadataObjects
            .compactMap { ($0 as? AVMetadataMachineReadableCodeObject)?.stringValue }
            .first
        guard let text else { return }
        // Delivered on the main queue, as asked for in `viewDidLoad`.
        MainActor.assumeIsolated {
            // Once: the camera keeps seeing the code until the sheet has gone.
            onRead?(text)
            onRead = nil
        }
    }
}
