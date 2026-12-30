// The Android app's own icons and wordmark, turned from its vector files into SVG.
import add from "@res/drawable/ic_add.xml?raw";
import check from "@res/drawable/ic_check.xml?raw";
import close from "@res/drawable/ic_close.xml?raw";
import computer from "@res/drawable/ic_computer.xml?raw";
import crown from "@res/drawable/ic_crown.xml?raw";
import error from "@res/drawable/ic_error.xml?raw";
import globe from "@res/drawable/ic_globe.xml?raw";
import left from "@res/drawable/ic_chevron_left.xml?raw";
import musicOff from "@res/drawable/ic_music_off.xml?raw";
import musicOn from "@res/drawable/ic_music_on.xml?raw";
import people from "@res/drawable/ic_people.xml?raw";
import person from "@res/drawable/ic_person.xml?raw";
import right from "@res/drawable/ic_chevron_right.xml?raw";
import share from "@res/drawable/ic_share.xml?raw";
import shop from "@res/drawable/ic_shopping_bag.xml?raw";
import soundOff from "@res/drawable/ic_sound_off.xml?raw";
import soundOn from "@res/drawable/ic_sound_on.xml?raw";
import star from "@res/drawable/ic_star.xml?raw";
import trophy from "@res/drawable/ic_trophy.xml?raw";
import word from "@res/drawable/krida_wordmark.xml?raw";

const read = (tag, name) => tag.match(new RegExp(`android:${name}="([^"]*)"`))?.[1];

/** One color for everything drawn in black or the app's ink; the die in the wordmark keeps its own. */
function svg(xml) {
  const paths = [...xml.matchAll(/<path[^>]*>/g)].map(([tag]) => {
    const color = read(tag, "fillColor");
    return `<path fill="${/^#(?!FF000000)/i.test(color) ? color : "currentColor"}" d="${read(tag, "pathData")}"/>`;
  });
  return `<svg viewBox="0 0 ${read(xml, "viewportWidth")} ${read(xml, "viewportHeight")}" aria-hidden="true">${paths.join("")}</svg>`;
}

export const icons = Object.fromEntries(Object.entries({ add, check, close, computer, crown, error, globe, left, musicOff, musicOn, people, person, right, share, shop, soundOff, soundOn, star, trophy, word }).map(([name, xml]) => [name, svg(xml)]));
