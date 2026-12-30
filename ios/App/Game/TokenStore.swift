import Foundation
import Security

protocol TokenStore {
    /// Nil when there is no token. Throws when one may exist but can't be read,
    /// so that a temporary failure never replaces the player.
    func load() throws -> String?
    func save(_ token: String) throws
    func clear() throws
}

struct KeychainTokenStore: TokenStore {
    struct Failure: Error { let status: OSStatus }

    private let query: [CFString: Any] = [
        kSecClass: kSecClassGenericPassword,
        kSecAttrService: "net.muhku.vankilapako",
        kSecAttrAccount: "player-token",
    ]

    func load() throws -> String? {
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query.merging([kSecReturnData: true]) { $1 } as CFDictionary, &item)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = item as? Data else { throw Failure(status: status) }
        return String(data: data, encoding: .utf8)
    }

    func save(_ token: String) throws {
        try clear()
        let attributes: [CFString: Any] = [
            kSecValueData: Data(token.utf8),
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlock,
        ]
        let status = SecItemAdd(query.merging(attributes) { $1 } as CFDictionary, nil)
        guard status == errSecSuccess else { throw Failure(status: status) }
    }

    func clear() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw Failure(status: status) }
    }
}
