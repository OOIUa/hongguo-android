// SPDX-License-Identifier: GPL-3.0-only
import { buildRaceRequest } from 'upstream-app-source';

// No host, method, extra headers, other routes, or executable input from the caller.
const identifier = value => typeof value === 'string' && /^[1-9][0-9]{0,29}$/.test(value);
globalThis.hgUpstreamVideoTab = function (episodeID, deviceID, installID, cdid) {
  if (![episodeID, deviceID, installID].every(identifier) ||
      typeof cdid !== 'string' || !/^[A-Za-z0-9._:-]{1,128}$/.test(cdid)) return '';
  try {
    const request = buildRaceRequest('video_tab', { device_id: deviceID, iid: installID, cdid }, episodeID);
    if (request.method !== 'GET' || request.body !== null) return '';
    return JSON.stringify({ url: request.url, headers: request.headers });
  } catch {
    return '';
  }
};
