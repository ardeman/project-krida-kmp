import type { APIRoute } from "astro";
import { guides } from "../guides";

/**
 * Pages worth finding in a search engine, each with its translation. Sign-in and settings
 * pages stay out. Add new public pages here.
 */
const pages: { id: string; en: string }[] = [
  { id: "", en: "en/" },
  ...guides.map((guide) => guide.path),
  { id: "uji/", en: "en/test/" },
  { id: "ajak/", en: "en/invite/" },
  { id: "merch/", en: "en/merch/" },
  { id: "catatan/", en: "en/changelog/" },
  { id: "aturan-piala/", en: "en/cup-rules/" },
  { id: "ketentuan/", en: "en/terms/" },
  { id: "privasi/", en: "en/privacy/" },
];

export const GET: APIRoute = ({ site }) => {
  const root = import.meta.env.BASE_URL.replace(/\/$/, "");
  const abs = (path: string) => new URL(`${root}/${path}`, site).href;
  const urls = pages.flatMap((page) => {
    const links = [["id", page.id], ["en", page.en], ["x-default", page.en]]
      .map(([lang, path]) => `<xhtml:link rel="alternate" hreflang="${lang}" href="${abs(path)}"/>`)
      .join("");
    return [page.id, page.en].map((path) => `<url><loc>${abs(path)}</loc>${links}</url>`);
  });
  return new Response(
    `<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:xhtml="http://www.w3.org/1999/xhtml">\n${urls.join("\n")}\n</urlset>\n`,
    { headers: { "Content-Type": "application/xml" } },
  );
};
