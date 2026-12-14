import SwiftUI
import AVFoundation
import Network
import CoreImage
import CoreImage.CIFilterBuiltins
import UIKit
import Darwin

final class CameraSenderModel: NSObject, ObservableObject {
    @Published var status = "Kamera belum dimulai"
    @Published var address = "Menyiapkan jaringan…"
    @Published var isRunning = false
    @Published var cameraName = "Belakang"
    @Published var frameCount = 0

    private let captureSession = AVCaptureSession()
    var previewSession: AVCaptureSession { captureSession }
    private let sessionQueue = DispatchQueue(label: "com.dsgame.camera.session")
    private let frameQueue = DispatchQueue(label: "com.dsgame.camera.frames")
    private let ciContext = CIContext()
    private var listener: NWListener?
    private var latestJPEG: Data?
    private let frameLock = NSLock()
    private var lastFrameTime = CMTime.zero
    private var currentPosition: AVCaptureDevice.Position = .back

    func start() {
        guard !isRunning else { return }
        status = "Meminta izin kamera…"
        AVCaptureDevice.requestAccess(for: .video) { [weak self] granted in
            guard let self else { return }
            Task { @MainActor in
                guard granted else {
                    self.status = "Izin kamera ditolak. Aktifkan di Settings iPhone."
                    return
                }
                self.configureCamera()
                self.startServer()
            }
        }
    }

    func stop() {
        listener?.cancel()
        listener = nil
        sessionQueue.async { [weak self] in self?.captureSession.stopRunning() }
        isRunning = false
        status = "Kamera dan server dihentikan"
    }

    func switchCamera() {
        currentPosition = currentPosition == .back ? .front : .back
        cameraName = currentPosition == .back ? "Belakang" : "Depan"
        sessionQueue.async { [weak self] in
            guard let self else { return }
            self.captureSession.beginConfiguration()
            if let old = self.captureSession.inputs.first { self.captureSession.removeInput(old) }
            if let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: self.currentPosition),
               let input = try? AVCaptureDeviceInput(device: device),
               self.captureSession.canAddInput(input) {
                self.captureSession.addInput(input)
            }
            self.captureSession.commitConfiguration()
        }
    }

    private func configureCamera() {
        sessionQueue.async { [weak self] in
            guard let self else { return }
            self.captureSession.beginConfiguration()
            self.captureSession.sessionPreset = .vga640x480
            if let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: self.currentPosition),
               let input = try? AVCaptureDeviceInput(device: device),
               self.captureSession.canAddInput(input) {
                self.captureSession.addInput(input)
            }
            let output = AVCaptureVideoDataOutput()
            output.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
            output.alwaysDiscardsLateVideoFrames = true
            output.setSampleBufferDelegate(self, queue: self.frameQueue)
            if self.captureSession.canAddOutput(output) { self.captureSession.addOutput(output) }
            self.captureSession.commitConfiguration()
            self.captureSession.startRunning()
        }
    }

    private func startServer() {
        do {
            let params = NWParameters.tcp
            params.allowLocalEndpointReuse = true
            let newListener = try NWListener(using: params, on: NWEndpoint.Port(rawValue: 8765)!)
            newListener.service = NWListener.Service(name: "DS-CAMERA", type: "_http._tcp")
            newListener.newConnectionHandler = { [weak self] connection in
                connection.start(queue: .global(qos: .userInitiated))
                self?.handle(connection)
            }
            newListener.stateUpdateHandler = { [weak self] state in
                Task { @MainActor in
                    switch state {
                    case .ready:
                        self?.isRunning = true
                        self?.status = "SIAP • Menunggu DS LIVE STUDIO"
                        self?.address = "http://\(Self.localWiFiAddress() ?? "IP tidak ditemukan"):8765"
                    case .failed(let error):
                        self?.status = "Server gagal: \(error.localizedDescription)"
                        self?.isRunning = false
                    case .cancelled:
                        self?.isRunning = false
                    default: break
                    }
                }
            }
            listener = newListener
            newListener.start(queue: .global(qos: .userInitiated))
        } catch {
            status = "Tidak bisa membuka port 8765: \(error.localizedDescription)"
        }
    }

    private func handle(_ connection: NWConnection) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 4096) { [weak self] data, _, _, error in
            guard let self, let data, error == nil,
                  let request = String(data: data, encoding: .utf8) else {
                connection.cancel()
                return
            }
            let path = request.components(separatedBy: " ").dropFirst().first ?? "/"
            if path == "/health" || path == "/" {
                self.respond(connection, status: "200 OK", type: "text/plain", body: Data("DS CAMERA READY".utf8))
            } else if path == "/snapshot" {
                self.frameLock.lock()
                let jpeg = self.latestJPEG
                self.frameLock.unlock()
                guard let jpeg else {
                    self.respond(connection, status: "503 Service Unavailable", type: "text/plain", body: Data("Camera frame not ready".utf8))
                    return
                }
                self.respond(connection, status: "200 OK", type: "image/jpeg", body: jpeg)
            } else {
                self.respond(connection, status: "404 Not Found", type: "text/plain", body: Data())
            }
        }
    }

    private func respond(_ connection: NWConnection, status: String, type: String, body: Data) {
        let header = "HTTP/1.1 \(status)\r\nContent-Type: \(type)\r\nContent-Length: \(body.count)\r\nCache-Control: no-store\r\nConnection: close\r\nAccess-Control-Allow-Origin: *\r\n\r\n"
        var response = Data(header.utf8)
        response.append(body)
        connection.send(content: response, completion: .contentProcessed { _ in connection.cancel() })
    }

    private static func localWiFiAddress() -> String? {
        var result: String?
        var interfaces: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&interfaces) == 0, let first = interfaces else { return nil }
        defer { freeifaddrs(interfaces) }
        for item in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let interface = item.pointee
            guard let addr = interface.ifa_addr, addr.pointee.sa_family == UInt8(AF_INET),
                  String(cString: interface.ifa_name).hasPrefix("en") else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            getnameinfo(addr, socklen_t(addr.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST)
            let value = String(cString: host)
            if value != "127.0.0.1" { result = value; break }
        }
        return result
    }
}

extension CameraSenderModel: AVCaptureVideoDataOutputSampleBufferDelegate {
    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        let timestamp = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)
        guard timestamp - lastFrameTime >= CMTime(seconds: 0.1, preferredTimescale: 600),
              let pixelBuffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        lastFrameTime = timestamp
        let image = CIImage(cvPixelBuffer: pixelBuffer)
        guard let cgImage = ciContext.createCGImage(image, from: image.extent),
              let data = UIImage(cgImage: cgImage).jpegData(compressionQuality: 0.55) else { return }
        frameLock.lock()
        latestJPEG = data
        frameLock.unlock()
        Task { @MainActor in self.frameCount += 1 }
    }
}

struct CameraSenderView: View {
    @StateObject private var model = CameraSenderModel()

    var body: some View {
        VStack(spacing: 18) {
            Text("DS GAME").font(.system(size: 16, weight: .black, design: .rounded)).foregroundStyle(.cyan)
            Text("DS CAMERA").font(.system(size: 32, weight: .heavy, design: .rounded))
            Text("KAMERA PENDAMPING").font(.caption).foregroundStyle(.secondary)
            CameraPreview(session: model.previewSession)
                .frame(maxWidth: .infinity).frame(height: 220)
                .clipShape(RoundedRectangle(cornerRadius: 20))
            Text("Kamera aktif: \\(model.cameraName)").font(.caption).foregroundStyle(.secondary)
            Text(model.status).font(.headline).multilineTextAlignment(.center)
            VStack(alignment: .leading, spacing: 8) {
                Label("Alamat kamera", systemImage: "wifi")
                Text(model.address).font(.system(.body, design: .monospaced)).textSelection(.enabled)
                Text("Port 8765 • JPEG snapshot • sekitar 10 fps").font(.caption).foregroundStyle(.secondary)
                Text("Frame diproses: \(model.frameCount)").font(.caption).foregroundStyle(.secondary)
            }.frame(maxWidth: .infinity, alignment: .leading).padding().background(Color.white.opacity(0.06)).clipShape(RoundedRectangle(cornerRadius: 14))
            Button { model.start() } label: {
                Text(model.isRunning ? "KAMERA AKTIF" : "MULAI KAMERA").frame(maxWidth: .infinity).padding()
                    .background(model.isRunning ? Color.green.opacity(0.25) : Color.blue).clipShape(RoundedRectangle(cornerRadius: 12))
            }.disabled(model.isRunning)
            HStack {
                Button("GANTI DEPAN / BELAKANG") { model.switchCamera() }.buttonStyle(.bordered)
                Button("STOP") { model.stop() }.buttonStyle(.bordered).tint(.red)
            }
            Text("Pastikan iPhone dan Fold3 terhubung ke Wi-Fi yang sama. Masukkan IP di DS LIVE STUDIO pada CAMERA 2 atau CAMERA 3.")
                .font(.footnote).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }.padding().background(Color.black).preferredColorScheme(.dark)
    }
}

private struct CameraPreview: UIViewRepresentable {
    let session: AVCaptureSession

    func makeUIView(context: Context) -> PreviewContainer {
        let view = PreviewContainer()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspectFill
        return view
    }

    func updateUIView(_ uiView: PreviewContainer, context: Context) {
        if uiView.previewLayer.session !== session {
            uiView.previewLayer.session = session
        }
    }
}

private final class PreviewContainer: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
}
