// The games this page has. Each one tells the shared page (main.js):
//   id, seats: { min, max, usual }   usual: the size of a player search (docs/protocol.md)
//   turned     an upright phone shows the whole stage on its side
//   options    [{ key, label, value, hint(value), choices?: [[value, label]] }]; without choices an on/off chip
//   lobby(options), rules(options)   texts from the page's options, or a room's
//   backdrop(stage)                  shows the board behind the menu; returns its resize(width, height)
//   dress(player)                    the player's cosmetics, or null
//   open(ui)                         puts a running table on the page and returns its view:
//     layout(width, height), paint(): what is shown now, async play(step): shows a snapshot and settles it,
//     detail(): the result's line, bubble(seat): where a reaction shows, close()
import { congklak } from "./congklak.js";
import { urut } from "./urut.js";

export const games = [congklak, urut];
export const gameOf = (id) => games.find((game) => game.id === id);
