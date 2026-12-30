import simd
import XCTest
@testable import Vankilapako

final class CardMotionTests: XCTestCase {
    private func run(_ motion: inout CardMotion, _ seconds: Float, each: (CardMotion) -> Void = { _ in }) {
        for _ in 0..<Int(seconds * 60) {
            motion.tick(1 / 60)
            each(motion)
        }
    }

    func testFollowsTheFingerWithALag() {
        var motion = CardMotion()
        motion.hold(x: 0.2, y: 0)
        motion.tick(1 / 60)
        XCTAssertGreaterThan(motion.position.x, 0)
        XCTAssertLessThan(motion.position.x, 0.1)
        run(&motion, 1)
        XCTAssertEqual(motion.position.x, 0.2, accuracy: 0.001)
    }

    func testLiftsBeforeItMovesFar() {
        var motion = CardMotion()
        motion.hold(x: -1, y: 0)
        run(&motion, 0.5) { XCTAssertGreaterThanOrEqual($0.lift, min(1, abs($0.position.x) * 12)) }
    }

    func testTheLeadingEdgeCurls() {
        for side: Float in [-1, 1] {
            var motion = CardMotion()
            motion.hold(x: side * 0.1, y: 0)
            run(&motion, 1)
            let little = motion.bend * side
            motion.hold(x: side * 0.3, y: 0)
            run(&motion, 1)
            XCTAssertGreaterThan(little, 0)
            XCTAssertGreaterThan(motion.bend * side, little)
            XCTAssertEqual(motion.side, side)
        }
    }

    func testKeepsItsMomentumThenSettles() {
        var motion = CardMotion()
        motion.hold(x: 0.25, y: 0.1)
        run(&motion, 0.05)
        let released = motion.position.x
        motion.letGo()
        motion.tick(1 / 60)
        XCTAssertGreaterThan(motion.position.x, released)
        run(&motion, 1.5)
        XCTAssertTrue(motion.isSettled)
    }

    func testSlowFramesStayStable() {
        var motion = CardMotion()
        motion.wait(side: 1)
        for _ in 0..<50 { motion.tick(0.1) }
        XCTAssertEqual(motion.position.x, 0.3, accuracy: 0.001)
        XCTAssertFalse(motion.isSettled)
    }

    func testReducedMotionFollowsExactlyWithoutOvershoot() {
        var motion = CardMotion()
        motion.calm = true
        motion.hold(x: 0.3, y: 0)
        motion.tick(1 / 60)
        XCTAssertEqual(motion.position.x, 0.3)
        run(&motion, 1)
        XCTAssertLessThan(motion.bend, 0.3)
        motion.letGo()
        run(&motion, 1.5) { XCTAssertGreaterThan($0.position.x, -0.001) }
    }

    func testBendingKeepsTheCardsWidth() {
        for bend: Float in [-0.9, 0, 0.9] {
            let line = CardSheet.curve(width: 0.22, bend: bend)
            let length = zip(line, line.dropFirst()).reduce(Float(0)) { $0 + hypot($1.1.x - $1.0.x, $1.1.z - $1.0.z) }
            XCTAssertEqual(length, 0.22, accuracy: 0.0001)
            XCTAssertEqual(line[CardSheet.columns / 2].x, 0)
        }
        let right = CardSheet.curve(width: 0.22, bend: 0.5), left = CardSheet.curve(width: 0.22, bend: -0.5)
        XCTAssertGreaterThan(right.last!.z, 0.01)
        XCTAssertEqual(right.last!.z, left.first!.z, accuracy: 0.0001)
    }

    func testTheSheetFacesOutwards() {
        let size = SceneLayout.CardSize(width: 0.22, height: 0.31, thickness: 0.0018)
        for bend: Float in [-0.6, 0, 0.6] {
            let vertices = CardSheet.vertices(size: size, bend: bend)
            XCTAssertEqual(vertices.count, CardSheet.vertexCount)
            let triangles = CardSheet.indices.flatMap { $0 }.map { vertices[Int($0)] }
            for i in stride(from: 0, to: triangles.count, by: 3) {
                let (a, b, c) = (triangles[i].place, triangles[i + 1].place, triangles[i + 2].place)
                let normal = triangles[i]
                XCTAssertGreaterThan(dot(cross(b - a, c - a), SIMD3(normal.normalX, normal.normalY, normal.normalZ)), 0)
            }
        }
    }
}

private extension CardSheet.Vertex {
    var place: SIMD3<Float> { [x, y, z] }
}
