/** Every game's "how to play" page, in the order of the games on the home page. */
export const guides = [
  { key: "congklak", name: { id: "Congklak", en: "Congklak" }, path: { id: "cara-main-congklak/", en: "en/how-to-play-congklak/" } },
  { key: "ular-tangga", name: { id: "Ular tangga", en: "Snakes & ladders" }, path: { id: "cara-main-ular-tangga/", en: "en/how-to-play-snakes-and-ladders/" } },
  { key: "ludo", name: { id: "Ludo", en: "Ludo" }, path: { id: "cara-main-ludo/", en: "en/how-to-play-ludo/" } },
  { key: "perang-kapal", name: { id: "Perang kapal", en: "Battleship" }, path: { id: "cara-main-perang-kapal/", en: "en/how-to-play-battleship/" } },
  { key: "gaple", name: { id: "Gaple", en: "Gaple" }, path: { id: "cara-main-gaple/", en: "en/how-to-play-gaple/" } },
  { key: "werewolf", name: { id: "Werewolf", en: "Werewolf" }, path: { id: "cara-main-werewolf/", en: "en/how-to-play-werewolf/" } },
  { key: "penyusup", name: { id: "Penyusup", en: "Impostor" }, path: { id: "cara-main-penyusup/", en: "en/how-to-play-impostor/" } },
  { key: "kata-berantai", name: { id: "Kata Berantai", en: "Word Chain" }, path: { id: "cara-main-kata-berantai/", en: "en/how-to-play-word-chain/" } },
  { key: "urut-angka", name: { id: "Urut Angka", en: "Number Hunt" }, path: { id: "cara-main-urut-angka/", en: "en/how-to-play-number-hunt/" } },
  { key: "balok", name: { id: "Balok", en: "Balok" }, path: { id: "cara-main-balok/", en: "en/how-to-play-balok/" } },
] as const;

export type GuideKey = (typeof guides)[number]["key"];
