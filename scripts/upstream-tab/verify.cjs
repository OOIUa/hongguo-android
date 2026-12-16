// SPDX-License-Identifier: GPL-3.0-only
// Offline contract tests. All inputs are synthetic, and the VM has no HTTP APIs.
'use strict';
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const candidates = ['Sources/Networking', 'app/src/main/assets']
  .map(p => path.resolve(__dirname, '../..', p, 'UpstreamVideoTab.js'));
const file = process.env.TAB_OUTPUT || candidates.find(p => fs.existsSync(p));
const context = vm.createContext({
  __hgTabRandom(n) {
    assert.ok(Number.isSafeInteger(n) && n > 0 && n <= 4096);
    return crypto.randomBytes(n).toString('base64');
  },
  __hgTabMD5(s) {
    const data = Buffer.from(s, 'base64');
    assert.ok(data.length <= 65536);
    return crypto.createHash('md5').update(data).digest('base64');
  }
}, {codeGeneration: {strings: false, wasm: false}});
vm.runInContext(fs.readFileSync(file, 'utf8'), context, { timeout: 3000 });
assert.deepEqual(Object.keys(context).sort(), ['__hgTabMD5','__hgTabRandom','hgUpstreamVideoTab']);
const testSession = ['1111111111111111111','2222222222222222222','00000000-1111-4222-8333-444444444444'];
const make = context.hgUpstreamVideoTab;
for (const id of ['', '0', '-5', '1234&another=1', '1'.repeat(31), '1/2', '7\n', 1234, null]) {
  assert.equal(make(id, ...testSession), '');
}
assert.equal(make('1234', '', ...testSession.slice(1)), '');
assert.equal(make('1234', ...testSession.slice(0,2), 'x\nextra-header'), '');
for (const episode of ['1234', '12345678901234567890', '9'.repeat(30)]) {
  const request = JSON.parse(make(episode, ...testSession));
  assert.deepEqual(Object.keys(request).sort(), ['headers','url']);
  const uri = new URL(request.url);
  assert.equal(uri.origin, 'https://api5-normal-sinfonlineb.fqnovel.com');
  assert.equal(uri.pathname, '/reading/bookapi/video_tab/multi_video_model/v1/');
  assert.ok(!uri.username && !uri.password && !uri.hash);
  const q = uri.searchParams;
  assert.equal(q.size,22);
  assert.equal(new Set(q.keys()).size,q.size);
  assert.equal(q.get('video_id'), episode);
  assert.deepEqual(['device_id','iid','cdid'].map(k => q.get(k)), testSession);
  assert.deepEqual(Object.keys(request.headers).map(k => k.toLowerCase()).sort(),
    ['accept','user-agent','x-helios','x-khronos','x-medusa']);
  assert.ok(Object.values(request.headers).every(v => typeof v === 'string' && /^[\x20-\x7E]{1,8192}$/.test(v)));
}
console.log('PASS offline upstream TAB: isolated runtime, exact route, request headers, session and episode binding, invalid input rejection');
