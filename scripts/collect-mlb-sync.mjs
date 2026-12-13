import { readFile, writeFile } from 'node:fs/promises';
import { pathToFileURL } from 'node:url';
import { factsFor, request, scoringPeriods, selectGames } from './export-mlb-fantasy-periods.mjs';

const mlb = 'https://statsapi.mlb.com/api/v1/';

export function planGameFetches(finals, checkpoint, today, lookbackDays, reconcileLimit) {
  const previous = new Map(checkpoint.map(game => [game.gamePk, game]));
  const listed = new Map(finals.map(game => [game.gamePk, game]));
  for (const game of checkpoint) {
    const official = listed.get(game.gamePk);
    if (!official || game.officialDate !== official.officialDate
        || Date.parse(game.startsAt) !== Date.parse(official.startsAt)) {
      throw Error(`Published game attribution requires review: ${game.gamePk}`);
    }
  }
  const cutoff = new Date(Date.parse(today) - lookbackDays * 86400000).toISOString().slice(0, 10);
  const older = [], required = [];
  for (const game of finals) {
    const known = previous.get(game.gamePk);
    if (!known || known.status !== game.status) {
      required.push(game);
    } else if (known.checkedAt?.slice(0, 10) !== today) {
      if (game.officialDate >= cutoff) required.push(game);
      else older.push(game);
    }
  }
  older.sort((a, b) => (previous.get(a.gamePk).checkedAt ?? '')
    .localeCompare(previous.get(b.gamePk).checkedAt ?? '') || a.gamePk - b.gamePk);
  return [...required, ...older.slice(0, reconcileLimit)];
}

export async function collectDelta(state, load = request) {
  const { season, leagueId, today, lookbackDays, reconcileLimit, budget } = state;
  let mlbRequests = 0, fantraxRequests = 0;
  const tracked = (url, options) => load(url, options, () => {
    if (new URL(url).hostname === 'statsapi.mlb.com') {
      if (mlbRequests >= budget) throw Object.assign(Error('MLB request budget exhausted'), { permanent: true });
      mlbRequests++;
    } else fantraxRequests++;
  });
  let scheduleSource = 'FANTRAX';
  const [schedule, periods] = await Promise.all([
    state.scheduleOnly ? null : tracked(mlb + `schedule?sportId=1&gameType=R&season=${season}`),
    scoringPeriods(season, leagueId, tracked).catch(error => {
      if (!state.periods?.length) throw error;
      scheduleSource = 'STORED';
      return state.periods;
    }),
  ]);
  if (periods.length !== (season === 2026 ? 24 : state.periods?.length || 26)) {
    throw Error('Incomplete Fantrax schedule');
  }
  if (state.scheduleOnly) {
    if (state.games.length) throw Error('Schedule-only mode requires a season without game facts');
    return { version: 1, season, leagueId, observedAt: new Date().toISOString(), periods, games: [],
      metrics: { mlbRequests, fantraxRequests, scheduleSource, playedClubs: [], peakRssKiB: process.resourceUsage().maxRSS } };
  }
  const { dates, totalGames } = schedule;
  if (!Array.isArray(dates) || !dates.length || !Number.isInteger(totalGames) || totalGames < 2000
      || dates.some(day => !Array.isArray(day.games))
      || dates.reduce((count, day) => count + day.games.length, 0) !== totalGames) {
    throw Error('Incomplete MLB schedule');
  }
  const allTime = [{ startsAt: `${season}-01-01`, endsAt: `${season + 1}-01-01` }];
  const finals = new Set(selectGames(dates, allTime).map(game => game.gamePk));
  const playedClubs = new Set();
  let gamesInProgress = false;
  let nextScheduledStart = null;
  for (const day of dates) for (const game of day.games) {
    gamesInProgress ||= ['Live', 'In Progress'].includes(game.status.abstractGameState)
      && !['Suspended', 'Postponed'].includes(game.status.detailedState);
    if (game.status.abstractGameState === 'Preview' && Date.parse(game.gameDate) > Date.now()) {
      if (nextScheduledStart === null || Date.parse(game.gameDate) < Date.parse(nextScheduledStart)) {
        nextScheduledStart = game.gameDate;
      }
    }
    if (finals.has(game.gamePk)) {
      playedClubs.add(game.teams.home.team.id);
      playedClubs.add(game.teams.away.team.id);
    }
  }
  let games = [];
  let weeksError = null;
  try {
    games = planGameFetches(selectGames(dates, periods), state.games, today, lookbackDays, reconcileLimit);
    if (games.length && games.length + mlbRequests + 1 > budget) throw Error('PERIOD_BUDGET_EXCEEDED');
    if (games.length) {
      const { teams } = await tracked(mlb + `teams?sportId=1&season=${season}`);
      const clubs = new Map((teams ?? []).map(team => [team.id, team]));
      if (clubs.size !== 30) throw Error('CLUB_DIRECTORY_INCOMPLETE');
      let next = 0;
      const workers = await Promise.allSettled(Array.from({ length: Math.min(4, games.length) }, async () => {
        while (!weeksError && next < games.length) {
          const game = games[next++];
          try {
            game.facts = await factsFor(game, clubs, null, tracked);
          } catch (error) {
            weeksError = `BOX_SCORE_FAILED_${game.gamePk}`;
            throw error;
          }
        }
      }));
      if (workers.some(worker => worker.status === 'rejected')) games = [];
    }
  } catch (error) {
    weeksError = /^[A-Z0-9_]{1,60}$/.test(error.message) ? error.message : 'GAME_ATTRIBUTION_OR_SOURCE_INVALID';
    games = [];
  }
  return { version: 1, season, leagueId, observedAt: new Date().toISOString(), periods, games,
    weeksError,
    metrics: { mlbRequests, fantraxRequests, regularSeasonFinals: finals.size, scheduleSource, playedClubs: [...playedClubs],
      gamesInProgress, nextScheduledStart, peakRssKiB: process.resourceUsage().maxRSS } };
}

async function main() {
  const [input, output] = process.argv.slice(2);
  const state = JSON.parse(await readFile(input, 'utf8'));
  await writeFile(output, JSON.stringify(await collectDelta(state)));
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
