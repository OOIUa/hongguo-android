// SPDX-License-Identifier: GPL-3.0-only
// The upstream browser adapter expects a host named Native. Keep it lexical to
// the bundle, with no network, files, cookies, account data or general IPC.
export const Native = Object.freeze({
  random(count) {
    if (!Number.isInteger(count) || count < 1 || count > 4096) throw new RangeError();
    const raw = globalThis.__hgTabRandom(count);
    if (!raw) throw new Error('Random source unavailable');
    return raw;
  },
  digest(algorithm, data) {
    if (algorithm !== 'md5' || typeof data !== 'string' || data.length > 87384) throw new TypeError();
    const raw = globalThis.__hgTabMD5(data);
    if (!raw) throw new Error('Digest unavailable');
    return raw;
  }
});

// JavaScriptCore has no DOM URL. The sole supported input is the constant
// batch endpoint in the pinned source. Native code also checks the result.
export class URL {
  constructor(input) {
    if (input !== 'https://api5-normal-sinfonlineb.fqnovel.com/reading/bookapi/video_tab/multi_video_model/v1/') {
      throw new TypeError('Unexpected endpoint');
    }
    this.href = input;
    this.protocol = 'https:';
    this.hostname = 'api5-normal-sinfonlineb.fqnovel.com';
    this.port = this.username = this.password = this.search = this.hash = '';
    Object.freeze(this);
  }
}
