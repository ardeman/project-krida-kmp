import Shared

/// Swift side of shared `BotNames`: pick several without bridging Kotlin `List` casts.
enum ComputerNames {
    static func pick(_ count: Int, avoiding taken: [String] = []) -> [String] {
        var used = taken
        return (0..<max(0, count)).map { _ in
            let name = BotNames.shared.next(taken: used)
            used.append(name)
            return name
        }
    }

    static func next(avoiding taken: [String] = []) -> String {
        BotNames.shared.next(taken: taken)
    }
}
