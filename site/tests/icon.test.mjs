import assert from "node:assert/strict";
import fs from "node:fs";
import test from "node:test";

/** Google Search reads no SVG: with that alone it showed a globe instead of the logo (2026-12-30). */
test("the logo is there in the forms Google Search reads", () => {
  const png = fs.readFileSync(new URL("../app/icon.png", import.meta.url)), ico = fs.readFileSync(new URL("../app/favicon.ico", import.meta.url));
  assert.equal(png.toString("latin1", 1, 4), "PNG");
  assert.equal(png.readUInt32BE(16), png.readUInt32BE(20));
  assert.ok(png.readUInt32BE(16) > 48);
  assert.deepEqual([ico.readUInt16LE(2), ico.readUInt16LE(4)], [1, 3]);
});
