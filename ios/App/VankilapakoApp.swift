import CoreText
import SwiftUI
#if DEBUG
import UIKit
#endif

@main
struct VankilapakoApp: App {
    @UIApplicationDelegateAdaptor private var delegate: AppDelegate

    init() {
        if let font = Bundle.main.url(forResource: "Jersey10", withExtension: "ttf") {
            CTFontManagerRegisterFontsForURL(font as CFURL, .process, nil)
        }
        #if DEBUG
        if ProcessInfo.processInfo.environment["PLAYTHROUGH_SPEED"] != nil {
            UIView.setAnimationsEnabled(false)
        }
        #endif
    }

    var body: some Scene {
        WindowGroup {
            // Unit tests run inside the app and shouldn't start a real game.
            if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil {
                GameView()
            }
        }
    }
}
