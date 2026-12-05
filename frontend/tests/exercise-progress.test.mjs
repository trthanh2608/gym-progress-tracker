import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import test from 'node:test'
import {
  aggregateProgress, filterProgress, formatProgressDate, layoutProgress,
} from '../src/utils/exerciseProgress.js'

const record = (date, weight, reps = 8) => ({ date, weight, reps })
const details = points => points.map(({ date, weight, reps }) => ({ date, weight, reps }))

test('aggregates by calendar date, retaining the heaviest set and its decimal weight and reps', () => {
  const later = record('2026-11-19', 25, 6)
  const heaviest = record('2026-11-16', 23.5, 8)
  const points = aggregateProgress([
    later, record('2026-11-16', 20, 10), heaviest, record('2026-11-16', 22, 9),
  ])
  assert.deepEqual(details(points), [heaviest, later])
})

test('equal maximum weights favor the highest known reps, independent of API row order', () => {
  const winner = record('2026-11-16', 23.5, 10)
  const rows = [record('2026-11-16', 23.5, null), winner, record('2026-11-16', 23.5, 8)]
  assert.deepEqual(details(aggregateProgress(rows)), [winner])
  assert.deepEqual(details(aggregateProgress([...rows].reverse())), [winner])
})

test('ignores invalid dates and weights and keeps valid weights if reps are unavailable', () => {
  const uncounted = record('2024-02-29', 23.5, null)
  assert.deepEqual(details(aggregateProgress([
    null, record(null, 10), record('2026-02-29', 10), record('2026-11-31', 10),
    record('2026-11-16T00:00:00Z', 10), record('2026-11-16', null),
    record('2026-11-16', '23.5'), record('2026-11-16', NaN), record('2026-11-16', Infinity),
    record('2026-11-16', -1), uncounted,
  ])), [uncounted])
  assert.equal(formatProgressDate(aggregateProgress([uncounted])[0].day), 'February 29, 2024')
})

test('empty or unavailable data has no layout', () => {
  assert.deepEqual(aggregateProgress(null), [])
  assert.deepEqual(aggregateProgress([]), [])
  assert.equal(layoutProgress([], 320), null)
})

test('a one-point chart has a centered marker and padded weight scale, even at 0 kg', () => {
  const points = aggregateProgress([record('2026-11-16', 0)])
  const layout = layoutProgress(points, 280)
  assert.equal(layout.markers[0].x, layout.plotWidth / 2)
  assert.equal(layout.dateTicks.length, 1)
  assert.ok(layout.weightTicks.length > 1)
  assert.ok(Number.isFinite(layout.markers[0].y))
})

test('flat and very large weights produce finite coordinates and weight ticks', () => {
  for (const weight of [23.5, Number.MAX_VALUE]) {
    const layout = layoutProgress(aggregateProgress([
      record('2026-11-16', weight), record('2026-11-17', weight),
    ]), 320)
    assert.equal(layout.markers[0].y, layout.markers[1].y)
    assert.ok(layout.markers.every(point => Number.isFinite(point.y)))
    assert.ok(layout.weightTicks.every(tick => Number.isFinite(tick.value) && Number.isFinite(tick.y)))
    assert.equal(new Set(layout.weightTicks.map(tick => tick.label)).size, layout.weightTicks.length)
  }
})

test('long and dense histories retain marker spacing and thin date labels for small screens', () => {
  const records = Array.from({ length: 120 }, (_, index) => {
    const date = new Date(Date.UTC(2024, 0, 1 + index * 9)).toISOString().slice(0, 10)
    return record(date, 20 + index / 2)
  })
  const layout = layoutProgress(aggregateProgress(records), 240)
  assert.equal(layout.markers.length, 120)
  assert.ok(layout.plotWidth > 240)
  assert.ok(layout.markers.every((point, index) => index === 0 || point.x - layout.markers[index - 1].x >= 28))
  assert.ok(layout.dateTicks.every((tick, index) => index === 0 || tick.x - layout.dateTicks[index - 1].x >= 92))
  assert.equal(layout.dateTicks.at(-1).x, layout.markers.at(-1).x)
})

test('7, 30, and 90 day ranges include today and the earliest eligible date', () => {
  const now = new Date(2026, 10, 16, 12)
  const points = aggregateProgress([
    record('2025-11-01', 10), record('2026-08-18', 15), record('2026-08-19', 20),
    record('2026-10-17', 21), record('2026-10-18', 22), record('2026-11-09', 23),
    record('2026-11-10', 23.5), record('2026-11-16', 24), record('2026-11-17', 25),
  ])
  const weights = days => filterProgress(points, days, now).map(point => point.weight)
  assert.deepEqual(weights(7), [23.5, 24])
  assert.deepEqual(weights(30), [22, 23, 23.5, 24])
  assert.deepEqual(weights(90), [20, 21, 22, 23, 23.5, 24])
  assert.deepEqual(weights(null), [10, 15, 20, 21, 22, 23, 23.5, 24, 25])
})

test('a timezone west of UTC preserves workout dates and uses the local current day across DST', () => {
  const moduleUrl = new URL('../src/utils/exerciseProgress.js', import.meta.url).href
  const script = `
    import assert from 'node:assert/strict'
    import { aggregateProgress, filterProgress, formatProgressDate } from ${JSON.stringify(moduleUrl)}
    const now = new Date('2026-03-09T01:00:00Z')
    assert.equal(now.getDate(), 8)
    const points = aggregateProgress(['2026-03-01', '2026-03-02', '2026-03-08', '2026-03-09']
      .map(date => ({ date, weight: 23.5, reps: 8 })))
    assert.equal(formatProgressDate(points[2].day), 'March 8, 2026')
    assert.deepEqual(filterProgress(points, 7, now).map(point => point.date), ['2026-03-02', '2026-03-08'])
  `
  const result = spawnSync(process.execPath, ['--input-type=module', '-e', script], {
    env: { ...process.env, TZ: 'America/Los_Angeles' }, encoding: 'utf8',
  })
  assert.equal(result.status, 0, result.stderr)
})
