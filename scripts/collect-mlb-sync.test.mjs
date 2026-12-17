import assert from 'node:assert/strict';
import test from 'node:test';
import { scoringPeriods } from './export-mlb-fantasy-periods.mjs';
import { collectDelta, planGameFetches } from './collect-mlb-sync.mjs';

const game = (gamePk, officialDate, startsAt = `${officialDate}T20:00:00Z`, status = 'Final') =>
  ({ gamePk, officialDate, startsAt, status });

test('queues both games of a doubleheader and rechecks recent and oldest games first', () => {
  const recent = game(1, '2026-04-09');
  const doubleheader = game(2, '2026-04-09', '2026-04-09T23:00:00Z');
  const old = game(3, '2026-04-01');
  const unchecked = game(4, '2026-04-02');
  const today = '2026-04-10';
  assert.deepEqual(planGameFetches([recent, doubleheader, old, unchecked], [
    { ...recent, checkedAt: '2026-04-09T23:40:00Z' },
    { ...old, checkedAt: '2026-04-05T00:00:00Z' }, unchecked,
  ], today, 2, 1).map(row => row.gamePk), [1, 2, 4]);
  assert.deepEqual(planGameFetches([recent], [{ ...recent, checkedAt: today }], today, 2, 1), []);
});

test('fails closed on an omitted or moved published game', () => {
  const published = game(1, '2026-04-01');
  assert.throws(() => planGameFetches([], [published], '2026-04-10', 2, 2), /requires review/);
  assert.throws(() => planGameFetches([game(1, '2026-04-02')], [published], '2026-04-10', 2, 2), /requires review/);
});

test('schedule credentials stay in the POST body and failures are sanitized', async () => {
  delete process.env.FANTRAX_API_KEY;
  await assert.rejects(scoringPeriods(2027, 'league', async () => assert.fail()), /FANTRAX_API_KEY/);
  process.env.FANTRAX_API_KEY = 'fixture-only';
  let sent;
  await assert.rejects(scoringPeriods(2027, 'league', async (url, options) => {
    sent = { url, options };
    throw Error(options.body);
  }), { message: 'Fantrax schedule request failed' });
  assert.equal(sent.url.search, '?leagueId=league');
  assert.equal(sent.options.method, 'POST');
  assert.equal(sent.options.redirect, 'error');
  assert.equal(JSON.parse(sent.options.body).apiKey, 'fixture-only');
});

test('preseason exports schedule only and rejects a truncated schedule or opening box score', async () => {
  process.env.FANTRAX_API_KEY = 'fixture-only';
  const state = { season: 2027, leagueId: 'fixture', today: '2027-04-01', lookbackDays: 2,
    reconcileLimit: 0, budget: 10, periods: [], games: [] };
  const boundary = index => Date.parse('2027-04-01T00:00:00Z') + index * 7 * 86400000;
  const scoringPeriods = Array.from({ length: 26 }, (_, index) => ({
    number: index + 1, startDate: new Date(boundary(index)).toISOString(),
    endDate: new Date(boundary(index + 1) - 1000).toISOString(),
  }));
  const games = Array.from({ length: 2430 }, (_, index) => ({
    gamePk: index + 1, officialDate: '2027-04-01', gameDate: '2027-04-01T20:00:00Z',
    gameType: 'R', status: { detailedState: 'Scheduled' },
  }));
  const load = async (url, options, attempt) => {
    attempt();
    const { pathname } = new URL(url);
    if (pathname.endsWith('getLeagueInfo')) return { seasonYear: 2027, playoffs: {}, scoringPeriods };
    if (pathname.endsWith('schedule')) return { totalGames: 2430, dates: [{ date: '2027-04-01', games }] };
    if (pathname.endsWith('teams')) return { teams: Array.from({ length: 30 }, (_, id) => ({ id })) };
    return { teams: { home: { players: {} } } };
  };
  const preseason = await collectDelta(state, load);
  assert.equal(preseason.metrics.regularSeasonFinals, 0);
  assert.deepEqual(preseason.games, []);
  const provisional = await collectDelta({ ...state, scheduleOnly: true }, load);
  assert.equal(provisional.metrics.mlbRequests, 0);
  assert.equal(provisional.periods.length, 26);
  games.pop();
  await assert.rejects(collectDelta(state, load), /Incomplete MLB schedule/);
  games.push({ ...games[0], gamePk: 2430, status: { detailedState: 'Final' },
    teams: { home: { team: { id: 1 } }, away: { team: { id: 2 } } } });
  const incomplete = await collectDelta(state, load);
  assert.equal(incomplete.weeksError, 'BOX_SCORE_FAILED_2430');
  assert.equal(incomplete.metrics.regularSeasonFinals, 1);
  assert.deepEqual(incomplete.games, []);
  const club = id => ({ team: { id }, players: {
    starter: { person: { id: id + 100, fullName: `Player ${id}` },
      stats: { batting: { homeRuns: 0 }, pitching: { outs: 9 } } },
  } });
  const complete = await collectDelta(state, async (url, options, attempt) => {
    if (new URL(url).pathname.endsWith('boxscore')) {
      attempt();
      return { teams: { home: club(1), away: club(2) } };
    }
    return load(url, options, attempt);
  });
  assert.equal(complete.weeksError, null);
  assert.equal(complete.games[0].facts[0].homeRuns, 0);
  assert.equal(complete.games[0].facts[0].rbi, null);
  assert.deepEqual(complete.metrics.playedClubs, [1, 2]);
});
