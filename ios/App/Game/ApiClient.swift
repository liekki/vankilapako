import Foundation

protocol Api {
    func createPlayer() async throws -> String
    func today(token: String) async throws -> GameState
    func guess(_ guess: Guess, token: String) async throws -> GuessResult
}

struct ApiClient: Api {
    #if DEBUG
    static let baseURL = URL(string: "http://localhost:5055")!
    #else
    static let baseURL = URL(string: "https://vankilapako.muhku.net")!
    #endif

    static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .iso8601
        return decoder
    }()

    private let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.timeoutIntervalForRequest = 10
        configuration.timeoutIntervalForResource = 10
        return URLSession(configuration: configuration)
    }()

    func createPlayer() async throws -> String {
        struct NewPlayer: Decodable { let token: String }
        let player: NewPlayer = try await send("POST", "v1/players")
        return player.token
    }

    func today(token: String) async throws -> GameState {
        try await send("GET", "v1/today", token: token)
    }

    func guess(_ guess: Guess, token: String) async throws -> GuessResult {
        try await send("POST", "v1/guess", token: token, body: JSONEncoder().encode(guess))
    }

    private func send<T: Decodable>(_ method: String, _ path: String, token: String? = nil, body: Data? = nil) async throws -> T {
        var request = URLRequest(url: Self.baseURL.appending(path: path))
        request.httpMethod = method
        request.httpBody = body
        if body != nil { request.setValue("application/json", forHTTPHeaderField: "Content-Type") }
        if let token { request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        guard let (data, response) = try? await session.data(for: request),
              let status = (response as? HTTPURLResponse)?.statusCode
        else { throw ApiError.unavailable }
        return try Self.decode(status: status, data: data)
    }

    static func decode<T: Decodable>(status: Int, data: Data) throws -> T {
        switch status {
        case 200..<300:
            if let value = try? decoder.decode(T.self, from: data) { return value }
        case 401:
            throw ApiError.unauthorized
        case 409:
            if let conflict = try? decoder.decode(Conflict.self, from: data) { throw ApiError.conflict(conflict) }
        default:
            break
        }
        throw ApiError.unavailable
    }
}
