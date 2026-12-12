import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const html = readFileSync(new URL('web/index.html', import.meta.url), 'utf8');
const script = html.slice(html.indexOf('<script>') + 8, html.lastIndexOf('</script>'));
new Function(script);
const source = script.slice(script.indexOf('async function fingerprintVideo'), script.indexOf("let activeTab ="));
const {fingerprintVideo, validateVideo} = new Function(source + '\nreturn {fingerprintVideo, validateVideo};')();
const bytes = new Uint8Array(4194305);
bytes[4194304] = 120;
const id = await fingerprintVideo(new Blob([bytes]));
assert.equal(id, 'vl1:5d090738d3950a5454a2f643223c44136d6c42662ef3cf8c62511faae3a059b5');
const items = [{video_fingerprint: id}];
validateVideo(items, id);
bytes[4096] = 1;
const changed = await fingerprintVideo(new Blob([bytes]));
assert.throws(() => validateVideo(items, changed));
assert.throws(() => validateVideo([...items, {video_fingerprint: changed}], null));
console.log('PC / Android fingerprint fixture and mismatched-video checks passed');
