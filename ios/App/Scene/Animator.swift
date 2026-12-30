import Foundation

/// Runs animations from the scene's frame updates. Starting one with a key that is in use ends the old one.
@MainActor
final class Animator {
    enum Ease {
        case linear, smooth, accelerate, decelerate, overshoot

        func apply(_ t: Float) -> Float {
            switch self {
            case .linear: t
            case .smooth: t * t * (3 - 2 * t)
            case .accelerate: t * t
            case .decelerate: 1 - (1 - t) * (1 - t)
            case .overshoot: 1 + 2.7 * pow(t - 1, 3) + 1.7 * pow(t - 1, 2)
            }
        }
    }

    private struct Job {
        var elapsed: Float = 0
        let duration: Float
        let ease: Ease
        let body: (Float) -> Void
        let done: () -> Void
    }

    private var jobs: [String: Job] = [:]

    func start(_ key: String, _ duration: Float, _ ease: Ease = .smooth, done: @escaping () -> Void = {}, _ body: @escaping (Float) -> Void) {
        cancel(key)
        jobs[key] = Job(duration: duration, ease: ease, body: body, done: done)
    }

    func run(_ key: String, _ duration: Float, _ ease: Ease = .smooth, _ body: @escaping (Float) -> Void) async {
        await withCheckedContinuation { continuation in
            start(key, duration, ease, done: { continuation.resume() }, body)
        }
    }

    func wait(_ key: String, _ duration: Float) async { await run(key, duration) { _ in } }

    func cancel(_ key: String) { jobs.removeValue(forKey: key)?.done() }

    func cancelAll() { jobs.keys.forEach(cancel) }

    /// Jumps to the end.
    func finish(_ key: String) {
        guard let job = jobs.removeValue(forKey: key) else { return }
        job.body(1)
        job.done()
    }

    func tick(_ delta: Float) {
        for key in Array(jobs.keys) {
            guard var job = jobs[key] else { continue }
            job.elapsed += delta
            if job.elapsed >= job.duration {
                finish(key)
            } else {
                jobs[key] = job
                job.body(job.ease.apply(job.elapsed / job.duration))
            }
        }
    }
}
