import { writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const [exporter, season, output, metricsFile, rawBudget] = process.argv.slice(2);
const originalFetch = globalThis.fetch;
let requests = 0;
globalThis.fetch = (url, options) => {
  if (new URL(url).hostname !== 'statsapi.mlb.com') throw Error('Unexpected season export host');
  if (requests >= Number(rawBudget)) throw Error('MLB season request budget exhausted');
  requests++;
  return originalFetch(url, options);
};
process.argv.splice(2, process.argv.length, '--export-season-v2', season, output);
try {
  const { main } = await import(pathToFileURL(resolve(exporter)).href);
  await main();
} finally {
  await writeFile(metricsFile, JSON.stringify({ mlbRequests: requests, peakRssKiB: process.resourceUsage().maxRSS }));
}
