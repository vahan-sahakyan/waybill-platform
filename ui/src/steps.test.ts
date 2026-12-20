import { expect, test } from 'vitest';
import { duration, moves, places, taken, waitingFor } from './steps';

test('every status can be reached', () => {
  const reached = new Set(moves.map(([, to]) => to));
  expect(Object.keys(places).filter(s => s !== 'DRAFT' && !reached.has(s as never))).toEqual([]);
});

test('knows which way was taken', () => {
  const at = '2026-01-01T00:00:00Z';
  const way = taken([
    { from: null, to: 'DRAFT', actor: 'trader', reason: null, at },
    { from: 'DRAFT', to: 'LODGED', actor: 'trader', reason: null, at },
    { from: 'LODGED', to: 'ASSESSED', actor: 'system', reason: null, at },
  ]);
  expect(way.has('LODGED-ASSESSED')).toBe(true);
  expect(way.has('LODGED-UNDER_REVIEW')).toBe(false);
});

test('only yellow and red wait for an officer', () => {
  const lodged = { status: 'LODGED', officer: null } as const;
  expect(waitingFor({ ...lodged, lane: null })).toContain('picking a lane');
  expect(waitingFor({ ...lodged, lane: 'GREEN' })).toContain('no officer');
  expect(waitingFor({ ...lodged, lane: 'RED' })).toContain('waiting for an officer');
});

test('durations use the unit that fits', () => {
  const start = '2026-01-01T00:00:00.000Z';
  expect(duration(start, '2026-01-01T00:00:00.240Z')).toBe('240 ms');
  expect(duration(start, '2026-01-01T00:00:02.500Z')).toBe('2.5 s');
  expect(duration(start, '2026-01-01T00:05:00.000Z')).toBe('5 min');
  expect(duration(start, '2026-01-03T00:00:00.000Z')).toBe('2 d');
});
