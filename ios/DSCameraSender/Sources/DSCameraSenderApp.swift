import SwiftUI

@main
struct DSCameraSenderApp: App {
    var body: some Scene {
        WindowGroup {
            CameraSenderView()
                .preferredColorScheme(.dark)
        }
    }
}
