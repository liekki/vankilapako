import UIKit
import UserNotifications

/// This phone's notifications. iOS shows them, and the server writes the texts.
@MainActor
final class ApplePhone: PushPhone {
    static let shared = ApplePhone()

    private struct NoAnswer: Error {}
    private var waiting: [UUID: CheckedContinuation<String, Error>] = [:]

    /// Set by PUSH in project.yml.
    #if PUSH_YES
    let available = true
    #else
    let available = false
    #endif

    func isAllowed() async -> Bool {
        switch await UNUserNotificationCenter.current().notificationSettings().authorizationStatus {
        case .authorized, .provisional, .ephemeral: true
        default: false
        }
    }

    func ask() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])) ?? false
    }

    func address() async throws -> String {
        let id = UUID()
        let timeout = Task {
            try await Task.sleep(for: .seconds(10))
            waiting.removeValue(forKey: id)?.resume(throwing: NoAnswer())
        }
        defer { timeout.cancel() }
        return try await withCheckedThrowingContinuation {
            waiting[id] = $0
            UIApplication.shared.registerForRemoteNotifications()
        }
    }

    /// Apple's answer, for everyone waiting for it.
    func received(_ answer: Result<Data, Error>) {
        let address = answer.map { $0.map { String(format: "%02x", $0) }.joined() }
        let all = waiting.values
        waiting = [:]
        for one in all { one.resume(with: address) }
    }

    func clearNotifications() {
        UNUserNotificationCenter.current().removeAllDeliveredNotifications()
    }

    func openSettings() {
        UIApplication.shared.open(URL(string: UIApplication.openNotificationSettingsURLString)!)
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(
        _ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken address: Data) {
        ApplePhone.shared.received(.success(address))
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        ApplePhone.shared.received(.failure(error))
    }

    /// Nothing is shown while the game is open.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions { [] }
}
