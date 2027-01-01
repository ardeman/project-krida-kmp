// The games this page has. Each one tells the shared page (main.js):
//   id, seats: { min, max, usual }   usual: the size of a player search (docs/protocol.md)
//   turned     an upright phone shows the whole stage on its side
//   typing     the page shrinks to what the keyboard leaves
//   options    [{ key, label, value, standard?, hint(value), choices?: [[value, label]] }]; without choices
//              an on/off chip; standard: what a player search uses when it is not value
//   lobby(options), rules(options)   texts from the page's options, or a room's
//   about?, passing?   the menu's line of a game without options, and for one screen
//   fix?(options, seats)             the options that work with this many players
//   unsaid?    options a room's lobby means when it leaves them out, where that is not the standard
//   unmixed?   on this page the others are all people or all computers
//   colors?    the pawn colors players pick in a waiting room
//   backdrop(root)                   shows the board on the menu's card; returns its resize(width, height);
//                                    an element of its own has the class "backdrop"
//   dress(player)                    the player's cosmetics, or null
//   open(ui)                         puts a running table on the page and returns its view:
//     layout(width, height), paint(): what is shown now, async play(step): shows a snapshot and settles it,
//     sharesWin?: everybody in first place won, instead of a draw,
//     claim?(seat, id, target): someone said a ready-made line,
//     idle?(): the next seat may act, tick?(seconds): of the countdown, refused?(reason): the host turned a move down,
//     throwsDie?: the dice-off is on its own board, holding?: the countdown waits,
//     saysResult?: it tells who won itself,
//     heading?(): the result's title or "", score?(): an element in place of its list of players,
//     colorOf?(seat): the seat's color in the finale, champions?(): { banner, entries } in place of its first three or four,
//     record?(seat): { score, place } for the personal best,
//     detail(): the result's line, bubble(seat): where a reaction shows, close(),
//     at?(spot): the place of a board tap in stage pixels, or null
import { balok } from "./balok.js";
import { congklak } from "./congklak.js";
import { gaple } from "./gaple.js";
import { kapal } from "./kapal.js";
import { kata } from "./kata.js";
import { ludo } from "./ludo.js";
import { penyusup } from "./penyusup.js";
import { ular } from "./ular.js";
import { urut } from "./urut.js";
import { werewolf } from "./werewolf.js";

/** In the order of the apps' menu. */
export const games = [congklak, ular, ludo, kapal, gaple, werewolf, penyusup, balok, kata, urut];
export const gameOf = (id) => games.find((game) => game.id === id);
