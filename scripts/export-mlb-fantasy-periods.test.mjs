import assert from 'node:assert/strict';
import test from 'node:test';
import { selectGames } from './export-mlb-fantasy-periods.mjs';

test('game-time cutoff, two doubleheader game IDs, and original suspended-game attribution', () => {
  const date = '2026-04-06';
  const start = date + 'T20:10:00Z';
  const game = (gamePk, gameDate, detailedState = 'Final') => ({
    gamePk, gameDate, officialDate: date, status: { detailedState }, gameType: 'R',
  });
  const original = game(2, start);
  const days = [
    { date, games: [game(1, date + 'T20:09:59Z'), original, game(3, date + 'T23:10:00Z'),
      game(4, start, 'Postponed'), game(5, start, 'Cancelled'), original] },
    { date: '2026-04-07', games: [{ ...original, resumedFromDate: date, gameDate: '2026-04-07T17:00:00Z' }] },
  ];
  assert.deepEqual(selectGames(days, [{ startsAt: '2026-04-06T20:10:00.000Z', endsAt: '2026-04-07T20:10:00.000Z' }])
    .map(item => item.gamePk), [2, 3]);
});
