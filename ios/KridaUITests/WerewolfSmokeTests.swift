import XCTest

/// Smoke: open Werewolf vs computers on a simulator, dismiss the role card, and see Night
/// with the village panel (Skip during the opening beat).
/// `xcodebuild test -scheme KridaUITests -only-testing:KridaUITests/WerewolfSmokeTests`
final class WerewolfSmokeTests: XCTestCase {
    func testOpensNightWithRole() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-skipAds", "-openWerewolf"]
        app.launch()

        let back = app.buttons["Back to menu"]
        XCTAssertTrue(back.waitForExistence(timeout: 45), "entered werewolf")
        add(keep(XCUIScreen.main.screenshot(), name: "werewolf-entered"))

        let night = app.staticTexts["Night"].firstMatch
        let role = app.staticTexts["Your role"].firstMatch
        XCTAssertTrue(
            night.waitForExistence(timeout: 15) || role.waitForExistence(timeout: 1),
            "night phase or role card\n\(app.debugDescription)")
        add(keep(XCUIScreen.main.screenshot(), name: "werewolf-night"))

        let done = app.buttons["Done"].firstMatch
        if done.waitForExistence(timeout: 2) {
            done.tap()
        }
        // Opening Night beat shows Skip on the village panel; otherwise Pass tonight (Doctor).
        let skip = app.buttons["Skip"].firstMatch
        let pass = app.buttons["Pass tonight"].firstMatch
        XCTAssertTrue(
            skip.waitForExistence(timeout: 5) || pass.waitForExistence(timeout: 2),
            "village Skip beat or night action\n\(app.debugDescription)")
        add(keep(XCUIScreen.main.screenshot(), name: "werewolf-village"))

        if skip.exists {
            skip.tap()
            _ = pass.waitForExistence(timeout: 3)
            add(keep(XCUIScreen.main.screenshot(), name: "werewolf-village-idle"))
        }
    }

    private func keep(_ shot: XCUIScreenshot, name: String) -> XCTAttachment {
        let a = XCTAttachment(screenshot: shot)
        a.name = name
        a.lifetime = .keepAlways
        return a
    }
}
