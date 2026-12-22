import XCTest

/// Uses Signal the way a person would, against a running agent that approves pairing by itself (ios/README.md).
/// TEST_RUNNER_AGENT is its address; TEST_RUNNER_SHOTS a folder for pictures of each step.
@MainActor
final class WalkthroughTests: XCTestCase {
    private let app = XCUIApplication()
    private var env: [String: String] { ProcessInfo.processInfo.environment }

    override func setUp() async throws { continueAfterFailure = true }

    private func shot(_ name: String) {
        Thread.sleep(forTimeInterval: 1.2)
        guard let dir = env["SHOTS"] else { return }
        try? app.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: dir).appendingPathComponent("t-\(name).png"))
    }

    private func see(_ text: String, _ seconds: TimeInterval = 10, line: UInt = #line) {
        XCTAssertTrue(app.staticTexts[text].firstMatch.waitForExistence(timeout: seconds), "“\(text)” isn't on screen", line: line)
    }

    /// The simulator takes a moment to switch screens.
    private func fold(_ hinge: XCUIHinge, _ angle: CGFloat) { hinge.angle = angle; Thread.sleep(forTimeInterval: 3) }

    private func tab(_ name: String) { app.buttons[name].firstMatch.tap() }

    private func connect() throws {
        let agent = try XCTUnwrap(env["AGENT"], "Set TEST_RUNNER_AGENT to the address of a test agent")
        app.launch()
        if !app.staticTexts["What's on?"].waitForExistence(timeout: 5) {
            let address = app.textFields.firstMatch
            XCTAssertTrue(address.waitForExistence(timeout: 5))
            shot("01-pair")
            address.tap()
            address.typeText(agent + "\n")
        }
        if !app.staticTexts["What's on?"].waitForExistence(timeout: 60) {
            shot("01-stuck")
            XCTFail("Not connected. On screen: \(app.staticTexts.allElementsBoundByIndex.map(\.label)), address: \(app.textFields.firstMatch.exists ? app.textFields.firstMatch.value ?? "" : "-")")
        }
    }

    /// "Low Orbit" is a video with subtitles, stopped at 1:05.
    func testVideo() throws {
        try connect()
        tab("Movies")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Low Orbit'")).firstMatch.tap()
        let resume = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Resume'")).firstMatch
        XCTAssertTrue(resume.waitForExistence(timeout: 5), "The movie doesn't offer to resume")
        shot("20-resume")
        resume.tap()
        let close = app.buttons["Close"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 10))
        Thread.sleep(forTimeInterval: 6)
        shot("21-playing")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75)).tap()
        let options = app.buttons["Quality, sound and subtitles"]
        XCTAssertTrue(options.waitForExistence(timeout: 4), "A tap doesn't bring the options back")
        options.tap()
        shot("21-menu")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Subtitles'")).firstMatch.tap()
        // Slower than the bar's own timer: the menu has to stay open.
        Thread.sleep(forTimeInterval: 5)
        shot("21-submenu")
        app.buttons.matching(NSPredicate(format: "label ==[c] 'English' OR label ==[c] 'en'")).firstMatch.tap()
        see("The harbor is left alone.")
        shot("22-subtitles")
        if !close.isHittable { app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75)).tap() }
        close.tap()
        XCTAssertTrue(resume.waitForExistence(timeout: 5), "Closing the video lost the place")
        shot("23-closed")
    }

    func testWalkthrough() throws {
        try connect()
        shot("02-home")

        tab("Movies")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Low Orbit'")).firstMatch.tap()
        XCTAssertTrue(app.buttons["Mark watched"].waitForExistence(timeout: 5))
        shot("03-movie")

        // Opening and closing keeps the movie on screen.
        let hinge = XCUIDevice.shared.hinge
        if let hinge {
            fold(hinge, .pi)
            XCTAssertTrue(app.buttons["Mark watched"].waitForExistence(timeout: 8), "Opening the phone lost the movie")
            see("Movies")
            shot("04-open-movie")
            fold(hinge, 1.9)
            shot("05-half-movie")
            fold(hinge, .pi)
        }
        // Turned the other way, the movie is still there.
        XCUIDevice.shared.orientation = .landscapeLeft
        Thread.sleep(forTimeInterval: 2)
        XCTAssertTrue(app.buttons["Mark watched"].waitForExistence(timeout: 5), "Turning the device lost the movie")
        shot("05-turned-movie")
        XCUIDevice.shared.orientation = .portrait
        Thread.sleep(forTimeInterval: 2)
        app.buttons["Mark watched"].tap()
        XCTAssertTrue(app.buttons["Mark unwatched"].waitForExistence(timeout: 5))
        app.buttons["Mark unwatched"].tap()

        tab("Home"); shot("06-open-home")
        // Opening something leaves the page where it was scrolled to.
        app.swipeUp()
        let top = app.staticTexts["What's on?"]
        XCTAssertFalse(top.isHittable)
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Copper Light'")).firstMatch.tap()
        XCTAssertTrue(app.buttons["Shuffle"].waitForExistence(timeout: 5))
        XCTAssertFalse(top.isHittable, "Opening an album scrolled Home back to the top")
        shot("06-scrolled-home")
        tab("TV")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'The Ballast'")).firstMatch.tap()
        shot("07-open-show")

        tab("Music")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Slow Harbor'")).firstMatch.tap()
        app.buttons["Play"].firstMatch.tap()
        let mini = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Open Now Playing'")).firstMatch
        XCTAssertTrue(mini.waitForExistence(timeout: 5))
        shot("08-open-album")
        mini.tap()
        XCTAssertTrue(app.buttons["Pause"].waitForExistence(timeout: 8), "The song isn't playing")
        shot("09-open-now")
        if let hinge {
            fold(hinge, 1.9)
            shot("10-half-now")
            fold(hinge, 0)
            XCTAssertTrue(app.buttons["Pause"].waitForExistence(timeout: 8), "Closing the phone stopped the song")
            shot("11-closed-now")
        }
        app.buttons["Close Now Playing"].tap()
        tab("Settings")
        app.buttons["Light"].tap(); app.buttons["Violet"].tap()
        shot("12-settings-light")
        app.buttons["Lime"].tap(); app.buttons["Match device"].tap()
    }
}
