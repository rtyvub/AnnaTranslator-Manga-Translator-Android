// Run the production scanner against a minimal canvas page without a browser dependency.
const assert = require("node:assert/strict");
const source = require("node:fs").readFileSync(require("node:path").join(__dirname, "../app/src/main/assets/manga_bridge.js"), "utf8");
function extract(start, end) {
    const i = source.indexOf("function " + start + "(");
    const j = source.indexOf("function " + end + "(", i);
    assert.ok(i >= 0 && j > i);
    return source.slice(i, j);
}
const scan = new Function("window", "document", [
    "const READER_CONTAINER_SELECTOR='', EXPLICIT_PAGE_IMG_SELECTOR='', isInExcludedZone=()=>false, isElementVisibleInDom=()=>true, compareDomReadingOrder=()=>0;",
    extract("chapterLocation", "toAbsoluteUrl"),
    extract("evaluateCanvasCandidate", "rasterizeImageToPng"),
    extract("scanImages", "findTargetImageElement"),
    "return scanImages;"
].join("\n"));
const reports = [];
let parts = [], tooLarge = false;
const window = {
    location: { href: "https://reader.example/Series/#/Ch1" }, scrollY: 0,
    AndroidMangaBridge: {
        onChapterSnapshot: json => reports.push(JSON.parse(json)),
        onSnapshotTooLarge: () => { tooLarge = true; },
        onSnapshotChunk(i, count, data) {
            if (i === 0) parts = [];
            assert.equal(i, parts.length);
            assert.ok(data.length <= 512000);
            parts.push(data);
            if (parts.length === count) this.onChapterSnapshot(parts.join(""));
        }
    }
};
let png = "data:image/png;base64," + "A".repeat(2100000);
const canvas = { width: 800, height: 1200, dataset: {}, getBoundingClientRect: () => ({top:0, width:800, height:1200}), toDataURL: () => png };
const run = scan(window, {getElementById: () => null, querySelector: () => null,
    querySelectorAll: q => ["canvas", "[data-manga-id]"].includes(q) ? [canvas] : []});
run(true);
assert.equal(reports[0].images[0].src, png);
assert.deepEqual(reports[0].images[0].candidates, []);
assert.equal(reports[0].pageUrl, window.location.href);
window.location.href = "https://reader.example/Series/#/ch1";
run(false);
run(false);
assert.equal(reports.length, 3);
assert.equal(reports[1].reset, true);
assert.equal(reports[2].epoch, 2);
assert.equal(reports[2].images[0].pageUrl, window.location.href);
png = "data:image/png;base64," + "B".repeat(8000001);
run(true);
assert.ok(tooLarge);
console.log("Canvas payload, size limit and hash-route checks passed.");
