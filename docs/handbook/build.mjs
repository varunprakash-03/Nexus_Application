// Compile only trusted, checked-in Markdown. The resulting handbook needs no server.
import { readFileSync, writeFileSync } from "node:fs";
import { marked } from "marked";

const read = path => readFileSync(new URL(path, import.meta.url), "utf8");
const chapters = [
  ["start", "Start on Windows"],
  ["databases", "Connect databases"],
  ["modules", "How it works"],
  ["demo", "Guided demo"],
  ["interview", "Interview practice"],
  ["portfolio", "Measured results"],
];

function chapter([id]) {
  let number = 0;
  const body = marked.parse(read("../" + id + ".md"))
    .replace(/<h([23])>/g, (_, level) => '<h' + level + ' id="' + id + '-' + ++number + '">')
    .replace(/<table>/g, '<div class="scroll" role="region" aria-label="Scrollable data table" tabindex="0"><table>')
    .replaceAll("</table>", "</table></div>")
    .replace(/href="([a-z]+)\.md"/g, (link, name) =>
      chapters.some(([key]) => key === name) ? 'href="#' + name + '"' : link);
  return '<article id="' + id + '">' + body + '</article>';
}
const navigation = chapters.map(([key,label]) =>
  '<a href="#' + key + '">' + label + '</a>').join("\n");
const output = read("layout.html")
  .replace("<!-- NAV -->", () => navigation)
  .replace("<!-- CHAPTERS -->", () => chapters.map(chapter).join("\n"));
writeFileSync(new URL("../index.html", import.meta.url), output);
