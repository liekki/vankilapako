import Foundation

enum MemberStatus: String, Codable {
    case notStarted = "not_started"
    case playing, escaped, out
}

struct Member: Codable, Equatable {
    let name: String
    let you: Bool
    let status: MemberStatus
    let bestStreak: Int
}

struct CellBlock: Codable, Equatable {
    let name: String
    let code: String
    let goal: Int
    let members: [Member]
}

struct BlockAnswer: Codable { let block: CellBlock? }

/// What a join code leads to.
struct BlockCheck: Codable, Equatable { let name: String }

enum BlockRefusal: String, Codable, Error {
    case unknownCode = "unknown_code"
    case nameTaken = "name_taken"
    case blockFull = "block_full"
    case alreadyInBlock = "already_in_block"
}

struct BlockFailure: Codable { let error: BlockRefusal }

protocol BlockApi {
    func block(token: String) async throws -> CellBlock?
    func checkCode(_ code: String, token: String) async throws -> BlockCheck
    func createBlock(name: String, token: String) async throws -> CellBlock
    func joinBlock(code: String, name: String, token: String) async throws -> CellBlock
    func leaveBlock(token: String) async throws
}

/// What was typed, tidied up for the server, or nil if it can't be right.
enum BlockInput {
    static func code(_ typed: String) -> String? {
        let code = typed.filter { !$0.isWhitespace && $0 != "-" }.uppercased()
        return code.wholeMatch(of: /[A-Z0-9]{6}/) == nil ? nil : code
    }

    static func name(_ typed: String) -> String? {
        let name = typed.trimmingCharacters(in: .whitespacesAndNewlines).precomposedStringWithCanonicalMapping
        return name.wholeMatch(of: /[A-Za-zÅÄÖåäö]{2,8}/) == nil ? nil : name
    }
}
