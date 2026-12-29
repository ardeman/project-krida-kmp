import texts from "@texts";
import { lang } from "./strings.js";

/** An element with [props] and [children]. */
export function make(tag, props = {}, ...children) {
  const el = Object.assign(document.createElement(tag), props);
  el.append(...children);
  return el;
}

/** A text of the Android app by its resource name; English fills in what has no translation. */
export function text(name, ...values) {
  const found = texts[lang][name] ?? texts.en[name] ?? name;
  return found.replace(/%(\d)\$(\+?)[sd]/g, (_, at, sign) => (sign && values[at - 1] >= 0 ? "+" : "") + values[at - 1]).replace(/%%/g, "%");
}
