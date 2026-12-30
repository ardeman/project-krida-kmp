import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { defineConfig } from "vite";

const at = (path) => fileURLToPath(new URL(path, import.meta.url));
const RES = "../../androidApp/src/main/res";

/** The Android app's own texts for the account screens, so the web says the same: `@texts`. */
const WANTED = /^(\w+_card_(?:players|tagline)$|menu_(?:prev|next)_game$|seat_(?:person|empty|n)$|opponent_computer$|account_title$|account_edit|account_player$|account_avatar(?!_plus)|progress_(?!ad_|watch_ad|sign_in|double)|shop_(?!remove_ads)|cups_(?!notify_|ask_|reminder)|plus_(?:title|active|grace|monthly_stars|privacy|terms|stats)$|stats_|ranks_|ranked_|room_|nearby_(code$|start$|qr_label|players_title|hint_|your_color|color_|you$|seat_|add_computer|remove_computer|waiting_friend|leave_room|joined_|room_host|cancel$)|online_(subtitle|host_hint|share$|join_needs_code)|account_friend|account_with_|account_failed|invite_|match_|urut_|kata_|balok_(?!card_|detail_|result)|gaple_(?!card_|detail_|title)|result_(balok|gaple|perang|ular|ludo)_detail$|ular_(option_|hint_|rule_|dice_off_|roll$|six_again$|player_(?!lost))|ludo_(option_|hint_|rule_|pick_|token_|burned_|capture_again$)|perang_kapal_(?!card_|detail_|title|player_)|penyusup_(?!card_|detail_(?!pass)|rules_)|werewolf_(?!card_|detail_(?!pass)|player_|rules_)|pass_|play_players$|sound_(?:on|off)$|music_(?:on|off)$|language(?:_|$)|finale_(?:you|wins|champion)|finale_team_|result_(?:new_best|best_place|wins_so_far|place_)|dice_(ocean|orchid)$|(congklak|ludo|ular|gaple|perang_kapal|balok|kata|urut)_title$)/;
const texts = {
  name: "krida-texts",
  resolveId: (id) => (id === "@texts" ? "\0texts" : null),
  load(id) {
    if (id !== "\0texts") return null;
    const read = (folder) => {
      const file = at(`${RES}/${folder}/strings.xml`);
      this.addWatchFile(file);
      const found = {};
      for (const [, key, text] of readFileSync(file, "utf8").matchAll(/<string name="(\w+)"[^>]*>([^<]*)<\/string>/g)) {
        if (WANTED.test(key)) found[key] = text.replace(/\\(['"@?])/g, "$1").replace(/\\n/g, " ").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&");
      }
      return found;
    };
    return `export default ${JSON.stringify({ en: read("values"), id: read("values-in") })}`;
  },
};

export default defineConfig({
  root: "app",
  base: "./",
  plugins: [texts],
  resolve: {
    alias: {
      // Kotlin output of `npm run rules`, and the Android app's own sounds and font.
      "@rules": at("./build/compileSync/js/main/productionExecutable/kotlin/krida-web-game.mjs"),
      "@site": at("../../web/public"),
      "@res": at(RES),
    },
  },
  server: {
    fs: { allow: [at("."), at(RES), at("../../web/public/krida-login.js")] },
    // The relay's account routes only answer the real site; while developing they come from a local relay.
    proxy: { "/dev-relay/": { target: "http://localhost:8787", ws: true, rewrite: (path) => path.replace("/dev-relay", "") } },
  },
  build: { outDir: "../dist", emptyOutDir: true, assetsInlineLimit: 0 },
});
