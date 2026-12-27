import Shared
import SwiftUI

/// Player colours of the games without pawns (Penyusup, Kata berantai, Urut angka, Werewolf): up
/// to eight seats, so more than the four pawn colours. Same order as the figures' clothes in
/// `WerewolfVillage.seatColor`. Same list as Android.
private let party: [Color] = [
    0x3F76BC, 0xB0473C, 0x3F8A55, 0x7B55B4, 0xB98218, 0x2E8C97, 0xB85C86, 0x737B86,
].map { Color(hex: $0) }

func partyColor(_ color: Int) -> Color { party[color % party.count] }

/// Colour of `seat` at a table whose play card picked `colors` (one index per seat; empty in rooms).
func partySeatColor(_ seat: Int, _ colors: [Int]) -> Color {
    partyColor(colors.indices.contains(seat) ? colors[seat] : seat)
}

/// The colour each seat on this phone plays in, stored as a permutation (see `LocalSeats`). The
/// board games share one, the games without pawns another. Same keys as Android.
enum PlayColors {
    static let pawnKey = "play.pawnColors"
    static let partyKey = "play.partyColors"
    static let pawnCount = 4
    static let partyCount = 8

    static func pawns(_ text: String) -> [Int] {
        // Before every seat could pick, only the lone person's colour was stored.
        let person = UserDefaults.standard.object(forKey: "play.personColor") as? Int ?? -1
        return order(text, pawnCount, person)
    }

    static func party(_ text: String) -> [Int] { order(text, partyCount, -1) }

    private static func order(_ text: String, _ count: Int, _ person: Int) -> [Int] {
        LocalSeats.shared.colorOrder(text: text.isEmpty ? nil : text, count: Int32(count), personColor: Int32(person)).map(\.intValue)
    }

    /// The stored text after `seat` takes `color`; a seat that held it gets the old one.
    static func picking(_ order: [Int], seat: Int, color: Int) -> String {
        let next = LocalSeats.shared.pickColor(order: order.map { KotlinInt(int: Int32($0)) }, seat: Int32(seat), color: Int32(color))
        return LocalSeats.shared.encodeColors(order: next)
    }

    /// Colour per seat, `-1` at an empty one.
    static func seats(_ seats: [LocalSeat], _ order: [Int]) -> [Int] {
        seats.indices.map { seats[$0] == .empty ? -1 : order[$0] }
    }
}
