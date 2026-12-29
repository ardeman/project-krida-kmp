// The games this page has. Each one tells the shared page (main.js):
//   id, seats: { min, max, usual }   usual: the size of a player search (docs/protocol.md)
//   turned     an upright phone shows the whole stage on its side
//   typing     the page shrinks to what the keyboard leaves
//   options    [{ key, label, value, standard?, hint(value), choices?: [[value, label]] }]; without choices
//              an on/off chip; standard: what a player search uses when it is not value
//   lobby(options), rules(options)   texts from the page's options, or a room's
//   backdrop(stage)                  shows the board behind the menu; returns its resize(width, height);
//                                    an element of its own has the class "backdrop"
//   dress(player)                    the player's cosmetics, or null
//   open(ui)                         puts a running table on the page and returns its view:
//     layout(width, height), paint(): what is shown now, async play(step): shows a snapshot and settles it,
//     idle?(): the next seat may act, tick?(seconds): of the countdown, refused?(reason): the host turned a move down,
//     saysResult?: it tells who won itself,
//     detail(): the result's line, bubble(seat): where a reaction shows, close()
import { balok } from "./balok.js";
import { congklak } from "./congklak.js";
import { kata } from "./kata.js";
import { urut } from "./urut.js";

export const games = [congklak, urut, kata, balok];
export const gameOf = (id) => games.find((game) => game.id === id);
