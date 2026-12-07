import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import test from 'node:test'
import {
  aggregateDailyNutrition,
  formatLocalCalendarDate,
  formatMetricValue,
  getAvailableNutritionDates,
  getLocalWeekBounds,
  layoutBodyWeightChart,
  parseNumericId,
  prepareBodyWeightTrend,
  resolveLogDate,
  summarizeWorkouts,
} from '../src/utils/dashboardMetrics.js'
import { sortLogsByDate } from '../src/utils/logMeasurements.js'

test('parseNumericId strictly rejects non-numeric placeholders and accepts finite numbers and numeric strings', () => {
  for (const invalid of [null, undefined, true, false, '', '   ', NaN, Infinity, -Infinity, 'abc', {}, []]) {
    assert.equal(parseNumericId(invalid), null)
  }
  assert.equal(parseNumericId(0), 0)
  assert.equal(parseNumericId('0'), 0)
  assert.equal(parseNumericId(42), 42)
  assert.equal(parseNumericId(' 42 '), 42)
})

test('formatMetricValue rounds symmetrically for positive, negative, zero, and small values', () => {
  assert.equal(formatMetricValue(120.1 + 10.2), 130.3)
  assert.equal(formatMetricValue(1.0005), 1.001)
  assert.equal(formatMetricValue(-1.0005), -1.001)
  assert.equal(formatMetricValue(-1.0004), -1)
  assert.equal(formatMetricValue(2.0035), 2.004)
  assert.equal(formatMetricValue(-2.0035), -2.004)
  assert.equal(formatMetricValue(4.0005), 4.001)
  assert.equal(formatMetricValue(-4.0005), -4.001)
  assert.equal(formatMetricValue(12.3455), 12.346)
  assert.equal(formatMetricValue(-12.3455), -12.346)
  assert.equal(formatMetricValue(100.0005), 100.001)
  assert.equal(formatMetricValue(-100.0005), -100.001)
  assert.equal(formatMetricValue(2.00349), 2.003)
  assert.equal(formatMetricValue(-2.00349), -2.003)
  assert.equal(formatMetricValue(4.00049), 4)
  assert.equal(formatMetricValue(-4.00049), -4)
  assert.equal(formatMetricValue(0.0004), 0)
  assert.equal(formatMetricValue(-0.0006), -0.001)
  assert.equal(formatMetricValue(1e-9), 0)
  assert.equal(formatMetricValue(-1e-9), 0)
  assert.equal(formatMetricValue(1e15), 1e15)
  assert.equal(Object.is(formatMetricValue(-0), 0), true)
  assert.equal(formatMetricValue(NaN), null)
  assert.equal(formatMetricValue(Infinity), null)
})

test('resolveLogDate accepts valid logDate, uses legacy fallback only when empty, and rejects malformed logDate', () => {
  assert.equal(resolveLogDate({ logDate: '2026-12-06' }), '2026-12-06')
  assert.equal(resolveLogDate({ measurementDate: '2026-12-05' }), '2026-12-05')
  assert.equal(resolveLogDate({ logDate: null, measurementDate: '2026-12-05' }), '2026-12-05')
  assert.equal(resolveLogDate({ logDate: '', measurementDate: '2026-12-05' }), '2026-12-05')
  assert.equal(resolveLogDate({ logDate: '   ', measurementDate: '2026-12-05' }), '2026-12-05')
  assert.equal(resolveLogDate({ logDate: '2026-02-30', measurementDate: '2026-12-05' }), null)
  assert.equal(resolveLogDate({ logDate: 'not-a-date', measurementDate: '2026-12-05' }), null)
})

test('aggregateDailyNutrition sums valid nutrients, keeps 0 distinct from all-missing, and normalizes duplicate IDs', () => {
  const empty = aggregateDailyNutrition([], '2026-12-06')
  assert.equal(empty.entryCount, 0)
  assert.deepEqual(empty.totals, { calories: null, protein: null, carbs: null, fat: null })

  const records = [
    { id: 2, logDate: '2026-12-06', calories: 1200.1, protein: 80.25, carbs: 0, fat: 30.4 },
    { id: '2', logDate: '2026-12-06', calories: 1200.1, protein: 80.25, carbs: 0, fat: 30.4 }, // duplicate string ID
    { id: 3, logDate: '2026-12-06', calories: 950.2, protein: 40.5, carbs: 0, fat: null },
    { id: 4, logDate: '2026-12-05', calories: 2000, protein: 140, carbs: 200, fat: null },
    { id: 5, logDate: null, measurementDate: '2026-12-06', calories: 100, protein: 10, carbs: 0, fat: 5 },
    { id: 6, logDate: '2026-02-30', measurementDate: '2026-12-06', calories: 9999, protein: 500, carbs: 500, fat: 500 },
    { id: null, logDate: '2026-12-06', calories: -10, protein: NaN, carbs: Infinity, fat: undefined },
  ]

  const dec6 = aggregateDailyNutrition(records, '2026-12-06')
  assert.equal(dec6.selectedDate, '2026-12-06')
  assert.equal(dec6.entryCount, 4)
  assert.equal(dec6.incompleteEntries, 2)
  assert.equal(dec6.totals.calories, 2250.3)
  assert.equal(dec6.totals.protein, 130.75)
  assert.equal(dec6.totals.carbs, 0)
  assert.equal(dec6.totals.fat, 35.4)

  const dec5 = aggregateDailyNutrition(records, '2026-12-05')
  assert.equal(dec5.entryCount, 1)
  assert.equal(dec5.incompleteEntries, 1)
  assert.equal(dec5.totals.calories, 2000)
  assert.equal(dec5.totals.fat, null) // all missing remains null

  const invalid = aggregateDailyNutrition(records, '2026-02-30')
  assert.equal(invalid.selectedDate, '')
  assert.equal(invalid.entryCount, 0)

  assert.deepEqual(getAvailableNutritionDates(records), ['2026-12-06', '2026-12-05'])
})

test('getLocalWeekBounds computes Monday-Sunday local weeks across calendar and DST boundaries', () => {
  const sunday = new Date(2026, 11, 6, 12, 0, 0) // Sunday Dec 6, 2026
  const monday = new Date(2026, 11, 7, 9, 0, 0) // Monday Dec 7, 2026
  const newYearBoundary = new Date(2026, 0, 2, 10, 0, 0) // Friday Jan 2, 2026 -> week started Mon Dec 29, 2025
  const yearEndBoundary = new Date(2025, 11, 31, 18, 0, 0) // Wednesday Dec 31, 2025 -> same week Mon Dec 29 .. Sun Jan 4

  const sunBounds = getLocalWeekBounds(sunday)
  assert.equal(sunBounds.todayDate, '2026-12-06')
  assert.equal(sunBounds.endDay - sunBounds.startDay, 6)
  assert.equal(sunBounds.todayDay, sunBounds.endDay)

  const monBounds = getLocalWeekBounds(monday)
  assert.equal(monBounds.todayDate, '2026-12-07')
  assert.equal(monBounds.todayDay, monBounds.startDay)
  assert.equal(monBounds.startDay - sunBounds.endDay, 1)

  const janBounds = getLocalWeekBounds(newYearBoundary)
  const decEndBounds = getLocalWeekBounds(yearEndBoundary)
  assert.equal(formatLocalCalendarDate(new Date(2025, 11, 29)), '2025-12-29')
  assert.equal(janBounds.startDay, decEndBounds.startDay)
  assert.equal(janBounds.endDay, decEndBounds.endDay)
  assert.equal(janBounds.todayDay - janBounds.startDay, 4)

  // Verify local calendar date behavior west of UTC in late evening (UTC is already next day).
  const script = `
    import assert from 'node:assert/strict';
    import { formatLocalCalendarDate, getLocalWeekBounds } from './src/utils/dashboardMetrics.js';
    const lateSunday = new Date('2026-11-01T23:30:00-08:00');
    assert.equal(formatLocalCalendarDate(lateSunday), '2026-11-01');
    const bounds = getLocalWeekBounds(lateSunday);
    assert.equal(bounds.todayDate, '2026-11-01');
    assert.equal(bounds.todayDay, bounds.endDay);
  `
  execFileSync(process.execPath, ['--input-type=module', '--eval', script], {
    cwd: new URL('..', import.meta.url),
    env: { ...process.env, TZ: 'America/Los_Angeles' },
  })
})

test('prepareBodyWeightTrend handles ID edge cases, preserves first/newest-sorted on equal IDs, and agrees with Dashboard KPI', () => {
  // Missing/boolean/empty/non-numeric IDs keep the first/newest-sorted record and never turn null into 0.
  const missingAndStringIds = prepareBodyWeightTrend([
    { id: 'legacy-newest', logDate: '2026-12-06', weight: 74.2 },
    { id: null, logDate: '2026-12-06', weight: 99.9 },
    { id: '', logDate: '2026-12-06', weight: 88.8 },
    { id: '   ', logDate: '2026-12-06', weight: 77.7 },
    { id: false, logDate: '2026-12-06', weight: 66.6 },
  ])
  assert.equal(missingAndStringIds.latest.weight, 74.2)

  // Equal numeric & numeric-string IDs keep the first record; strictly higher numeric ID replaces lower/missing.
  const equalIdTrend = prepareBodyWeightTrend([
    { id: 2, logDate: '2026-12-06', weight: 75.5 },
    { id: '2', logDate: '2026-12-06', weight: 73.1 },
  ])
  assert.equal(equalIdTrend.latest.weight, 75.5)

  // Symmetric negative delta rounding check + KPI card vs chart agreement after sortLogsByDate.
  const sortedCollection = sortLogsByDate([
    { id: 1, logDate: '2026-12-01', weight: 75.0005 },
    { id: '5', logDate: '2026-12-06', weight: 74.0 },
    { id: 4, logDate: '2026-12-06', weight: 76.2 },
    { id: 9, logDate: '2026-02-30', measurementDate: '2026-12-06', weight: 90.0 },
  ])
  const kpiLatest = sortedCollection.find((record) => record.logDate)
  const trend = prepareBodyWeightTrend(sortedCollection)
  assert.equal(kpiLatest.weight, 74.0)
  assert.equal(trend.latest.weight, kpiLatest.weight)
  assert.equal(trend.delta, -1.001)

  // Mixed/invalid same-day IDs rank valid numeric IDs ahead of invalid/missing IDs consistently.
  for (const [label, records, expectedWeight] of [
    ['bad string vs numeric 10', [{ id: 'bad', logDate: '2026-12-06', weight: 80.0 }, { id: 10, logDate: '2026-12-06', weight: 74.0 }], 74.0],
    ['null vs numeric 0', [{ id: null, logDate: '2026-12-06', weight: 80.0 }, { id: 0, logDate: '2026-12-06', weight: 74.0 }], 74.0],
    ['boolean true vs numeric 0', [{ id: true, logDate: '2026-12-06', weight: 80.0 }, { id: 0, logDate: '2026-12-06', weight: 74.0 }], 74.0],
    ['4-decimal weight formatting parity', [{ id: 1, logDate: '2026-12-06', weight: 74.1234 }], 74.123],
  ]) {
    const sorted = sortLogsByDate(records)
    const sortedTrend = prepareBodyWeightTrend(sorted)
    assert.equal(formatMetricValue(sorted[0].weight), expectedWeight, `${label}: sortLogsByDate winner`)
    assert.equal(sortedTrend.latest.weight, expectedWeight, `${label}: trend winner`)
    assert.equal(sortedTrend.latest.weight, formatMetricValue(sorted[0].weight), `${label}: parity`)
  }

  // Invalid/object/array IDs preserve original relative order on the same day behind valid numeric IDs.
  const orderedInvalid = sortLogsByDate([
    { id: {}, logDate: '2026-12-06', weight: 81.1 },
    { id: [], logDate: '2026-12-06', weight: 82.2 },
    { id: 'bad', logDate: '2026-12-06', weight: 83.3 },
    { id: null, logDate: '2026-12-06', weight: 84.4 },
    { id: -5, logDate: '2026-12-06', weight: 79.9 },
  ])
  assert.deepEqual(orderedInvalid.map((record) => record.weight), [79.9, 81.1, 82.2, 83.3, 84.4])
  assert.equal(prepareBodyWeightTrend(orderedInvalid).latest.weight, 79.9)
})

test('prepareBodyWeightTrend and layoutBodyWeightChart handle empty, single, identical, chronological, and invalid data', () => {
  const emptyTrend = prepareBodyWeightTrend([])
  assert.deepEqual(emptyTrend.points, [])
  assert.equal(layoutBodyWeightChart(emptyTrend.points, 500), null)

  const singleTrend = prepareBodyWeightTrend([{ id: 1, logDate: '2026-12-01', weight: 74.5 }])
  assert.equal(singleTrend.points.length, 1)
  assert.equal(singleTrend.delta, null)
  const singleLayout = layoutBodyWeightChart(singleTrend.points, 420)
  assert.ok(singleLayout && Number.isFinite(singleLayout.markers[0].y))
  assert.equal(singleLayout.markers[0].x, singleLayout.plotWidth / 2)

  const flatTrend = prepareBodyWeightTrend([
    { id: 1, logDate: '2026-12-01', weight: 70 },
    { id: 2, logDate: '2026-12-03', weight: 70 },
  ])
  assert.equal(flatTrend.delta, 0)
  const flatLayout = layoutBodyWeightChart(flatTrend.points, 480)
  assert.equal(flatLayout.markers[0].y, flatLayout.markers[1].y)
  assert.ok(flatLayout.weightTicks.length >= 2)
})

test('summarizeWorkouts deduplicates IDs, filters malformed sets, sorts unsorted history, and counts accurately', () => {
  const now = new Date(2026, 11, 6, 15, 0, 0) // Sunday Dec 6, 2026 -> week is Nov 30 .. Dec 6
  const workouts = [
    { id: 1, workoutDate: '2026-12-06' }, // Sunday (this week)
    { id: 2, workoutDate: '2026-12-06' }, // same day -> still 1 unique training day
    { id: '2', workoutDate: '2026-12-06' }, // duplicate string ID -> skipped
    { id: 3, workoutDate: '2026-11-30' }, // Monday (start of this week)
    { id: 4, workoutDate: '2026-11-29' }, // previous Sunday (outside week)
    { id: null, workoutDate: '2026-12-04' }, // missing IDs stay distinct
    { id: undefined, workoutDate: '2026-12-04' },
    { id: 5, workoutDate: '2026-02-30' }, // invalid date -> counted in totalLogs, not training days or week
  ]
  const unsortedHistory = [
    { id: 4, exerciseName: 'Deadlift', workoutDate: '2026-11-29', sets: [{ id: 104 }, { id: 105 }] },
    { id: 1, exerciseName: 'Bench Press Older ID', workoutDate: '2026-12-06', sets: [null, 'bad', [1], { id: 101 }] },
    { id: '1', exerciseName: 'Duplicate Bench Entry', workoutDate: '2026-12-06', sets: [{ id: 999 }] }, // dup workout ID skipped
    { id: 2, exerciseName: 'Squat Higher ID', workoutDate: '2026-12-06', sets: [{ id: 103 }, { id: '103' }, {}] }, // dup set 103 skipped; un-ID'd object counts once
    { id: null, exerciseName: 'Missing ID Old Row', workoutDate: '2026-12-02', sets: [{}] },
    { id: 3, exerciseName: 'Row', workoutDate: '2026-11-30', sets: [] },
    { id: 5, exerciseName: 'Invalid Date Row', workoutDate: '2026-02-30', sets: [{ id: 106 }] },
  ]

  const stats = summarizeWorkouts(workouts, unsortedHistory, now)
  assert.equal(stats.totalLogs, 7)
  assert.equal(stats.logsThisWeek, 5)
  assert.equal(stats.totalTrainingDays, 4)
  assert.equal(stats.trainingDaysThisWeek, 3)
  assert.equal(stats.totalSets, 7) // 104, 105, 101, 103, {}, {} (Missing ID Old Row), 106 -> 7 valid sets
  assert.equal(stats.setsThisWeek, 4) // 101, 103, {}, {}
  assert.deepEqual(
    stats.recentActivity.map((item) => [item.exerciseName, item.workoutDate, item.setCount]),
    [
      ['Squat Higher ID', '2026-12-06', 2],
      ['Bench Press Older ID', '2026-12-06', 1],
      ['Missing ID Old Row', '2026-12-02', 1],
      ['Row', '2026-11-30', 0],
      ['Deadlift', '2026-11-29', 2],
    ],
  )
})
