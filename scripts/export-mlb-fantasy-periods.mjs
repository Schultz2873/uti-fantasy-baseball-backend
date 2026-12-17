import { mkdir, readFile, writeFile, rename } from 'node:fs/promises';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const mlb = 'https://statsapi.mlb.com/api/v1/';
const finalized = new Set(['Final', 'Completed Early', 'Game Over']);
const fields = {
  HITTER: ['runs', 'homeRuns', 'rbi', 'totalBases', 'baseOnBalls', 'stolenBases', 'caughtStealing', 'hits', 'atBats'],
  PITCHER: ['strikeOuts', 'earnedRuns', 'outs', 'baseOnBalls', 'hits', 'atBats', 'saves', 'holds', 'blownSaves'],
};

export async function request(url, options, onAttempt = () => {}) {
  for (let attempt = 0; ; attempt++) {
    onAttempt();
    let retryAfter = 0;
    try {
      const response = await fetch(url, { ...options, signal: AbortSignal.timeout(25000) });
      const retry = response.headers.get('Retry-After');
      if (retry) retryAfter = /^\d+$/.test(retry) ? Number(retry) * 1000 : Date.parse(retry) - Date.now();
      if (!response.ok && response.status < 500 && ![408, 429].includes(response.status)) {
        throw Object.assign(Error(`HTTP ${response.status} from ${new URL(url).hostname}`), { permanent: true });
      }
      if (!response.ok) throw Error(`HTTP ${response.status} from ${url.hostname ?? new URL(url).hostname}`);
      return await response.json();
    } catch (error) {
      if (attempt === 3 || error.permanent) throw error;
      if (retryAfter > 60000) throw Error('Provider retry delay exceeds the collection window');
      await new Promise(resolve => setTimeout(resolve, Math.max(retryAfter || 0, 800 * (attempt + 1)) + Math.random() * 250));
    }
  }
}

function parseTime(value) {
  return new Date(value.replace(/([+-]\d{2})(\d{2})$/, '$1:$2')).toISOString();
}

export async function scoringPeriods(season, leagueId, load = request) {
  const apiKey = process.env.FANTRAX_API_KEY?.trim();
  if (!apiKey) throw Error('FANTRAX_API_KEY is required for Fantrax schedules');
  const response = await load(new URL(`https://www.fantrax.com/fxea/general/getLeagueInfo?leagueId=${leagueId}`), {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    redirect: 'error',
    body: JSON.stringify({ leagueId, excludePlayerInfo: true, apiKey }),
  }).catch(() => { throw Error("Fantrax schedule request failed"); });
  if (Number(response.seasonYear) !== season || !response.scoringPeriods?.length || !response.playoffs) {
    throw Error('Unexpected Fantrax league schedule');
  }
  return response.scoringPeriods.map(({ number, startDate, endDate }) => ({
    number, startsAt: parseTime(startDate),
    endsAt: new Date(Date.parse(parseTime(endDate)) + 1000).toISOString(),
    playoff: response.playoffs.used === true && number >= response.playoffs.firstPlayoffPeriod,
  })).sort((a, b) => a.number - b.number);
}

export function selectGames(dates, periods) {
  const unique = new Map();
  const windows = periods.map(period => [Date.parse(period.startsAt), Date.parse(period.endsAt)]);
  for (const day of dates) {
    for (const game of day.games) {
      if (game.gameType !== 'R' || !finalized.has(game.status.detailedState)) continue;
      // MLB can list one suspended game on both dates. Only the original official listing establishes its time.
      if (day.date !== game.officialDate || game.resumedFromDate) continue;
      const startsAt = parseTime(game.gameDate);
      const start = Date.parse(startsAt);
      if (!windows.some(([first, end]) => start >= first && start < end)) continue;
      const previous = unique.get(game.gamePk);
      if (previous && previous.startsAt !== startsAt) throw Error(`Conflicting game start for ${game.gamePk}`);
      unique.set(game.gamePk, { gamePk: game.gamePk, officialDate: game.officialDate, startsAt, status: game.status.detailedState });
    }
  }
  return [...unique.values()].sort((a, b) => a.gamePk - b.gamePk);
}

export async function factsFor(game, abbreviations, cache, load = request) {
  const file = cache && resolve(cache, `${game.gamePk}.json`);
  if (file) {
    try { return JSON.parse(await readFile(file, 'utf8')).map(fact => ({
      ...fact, clubName: abbreviations.get(fact.clubId)?.name,
    })); } catch (error) {
      if (error.code !== 'ENOENT') throw error;
    }
  }
  const { teams } = await load(mlb + `game/${game.gamePk}/boxscore`);
  if (!teams?.home?.players || !teams?.away?.players) throw Error(`Incomplete box score for ${game.gamePk}`);
  const facts = [];
  for (const { team, players } of Object.values(teams)) {
    if (!Object.values(players).some(player => Object.keys(player.stats?.batting ?? {}).length)
        || !Object.values(players).some(player => Object.keys(player.stats?.pitching ?? {}).length)) {
      throw Error(`Incomplete club lines for ${game.gamePk}`);
    }
    const club = abbreviations.get(team.id);
    if (!club) throw Error(`Unknown MLB club ${team.id}`);
    for (const { person, stats } of Object.values(players)) {
      for (const [role, group] of [['HITTER', 'batting'], ['PITCHER', 'pitching']]) {
        const total = stats?.[group];
        if (!total || !Object.keys(total).length) continue;
        const values = Object.fromEntries(fields[role].map(field => [field, total[field] ?? null]));
        facts.push({ mlbId: person.id, name: person.fullName, role, clubId: team.id,
          club: club.abbreviation, clubName: club.name, ...values });
      }
    }
  }
  if (!facts.some(fact => fact.role === 'HITTER') || !facts.some(fact => fact.role === 'PITCHER')) {
    throw Error(`Missing batting or pitching in box score ${game.gamePk}`);
  }
  facts.sort((a, b) => a.mlbId - b.mlbId || a.clubId - b.clubId || a.role.localeCompare(b.role));
  if (file) {
    await writeFile(file + '.tmp', JSON.stringify(facts));
    await rename(file + '.tmp', file);
  }
  return facts;
}

async function main() {
  const [rawSeason, leagueId, output, option] = process.argv.slice(2);
  const season = Number(rawSeason);
  if (![2026, 2027].includes(season) || !/^[a-z\d]+$/i.test(leagueId ?? '') || !output
      || (option && !['--schedule-only', '--resume'].includes(option))) {
    throw Error('Usage: node scripts/export-mlb-fantasy-periods.mjs <season> <Fantrax league ID> <output.json> [--schedule-only|--resume]');
  }
  const observedAt = new Date().toISOString();
  const periods = await scoringPeriods(season, leagueId);
  if (season === 2026 && periods.length !== 24) throw Error('Expected the 24 verified 2026 scoring periods');
  let games = null;
  if (option !== '--schedule-only') {
    const [{ dates }, { teams }] = await Promise.all([
      request(mlb + `schedule?sportId=1&gameType=R&season=${season}`),
      request(mlb + `teams?sportId=1&season=${season}`),
    ]);
    if (!dates?.length || teams?.length !== 30) throw Error('Incomplete MLB schedule or club directory');
    games = selectGames(dates, periods);
    const abbreviations = new Map(teams.map(team => [team.id, team]));
    const cache = option === '--resume' ? resolve(output + '.boxscores') : null;
    if (cache) await mkdir(cache, { recursive: true });
    let next = 0;
    let completed = 0;
    await Promise.all(Array.from({ length: 12 }, async () => {
      while (next < games.length) {
        const game = games[next++];
        game.facts = await factsFor(game, abbreviations, cache);
        if (++completed % 250 === 0) console.log(`Collected ${completed}/${games.length} games`);
      }
    }));
  }
  const temporary = output + '.tmp';
  await writeFile(temporary, JSON.stringify({ version: 1, season, leagueId, observedAt, periods, games }));
  await rename(temporary, output);
  console.log(`Exported ${season}: ${periods.length} periods and ${games?.length ?? 0} games`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
