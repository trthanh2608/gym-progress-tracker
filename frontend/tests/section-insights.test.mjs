import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import test from 'node:test'
import {
  aggregateDailyNutrition,
  formatLocalCalendarDate,
  prepareBodyWeightTrend,
} from '../src/utils/dashboardMetrics.js'
import { sortLogsByDate } from '../src/utils/logMeasurements.js'
import {
  groupNutritionLogsByDate,
  summarizeBodyWeightHistory,
} from '../src/utils/sectionInsights.js'

test('groupNutritionLogsByDate handles empty, null, non-array, and invalid-element inputs safely', () => {
  for (const input of [[], null, undefined, 'bad', 123, {}, [null, undefined, 'row', 42, []]]) {
    assert.deepEqual(groupNutritionLogsByDate(input, '2026-12-06'), [])
  }

  const validRecord = { id: 3, logDate: '2026-12-06', calories: 520, protein: 40, carbs: 50, fat: 15 }
  const mixed = groupNutritionLogsByDate([null, undefined, 'row', 42, [], validRecord], '2026-12-06')
  assert.equal(mixed.length, 1)
  assert.equal(mixed[0].date, '2026-12-06')
  assert.equal(mixed[0].entries.length, 1)
  assert.equal(mixed[0].entries[0], validRecord)
  assert.equal(mixed[0].summary.entryCount, 1)
  assert.equal(mixed[0].summary.totals.calories, 520)
})

test('groupNutritionLogsByDate groups single and multi-meal records in descending date order and preserves references', () => {
  const breakfast = { id: 1, logDate: '2026-12-05', calories: 420.1, protein: 30, carbs: 45, fat: 12 }
  const lunch = { id: 2, logDate: '2026-12-06', calories: 650.2, protein: 45.5, carbs: 60.2, fat: 20 }
  const dinner = { id: 5, logDate: '2026-12-06', calories: 700.1, protein: 50, carbs: 70.1, fat: 18.4 }

  const single = groupNutritionLogsByDate([breakfast], '2026-12-05')
  assert.equal(single.length, 1)
  assert.equal(single[0].date, '2026-12-05')
  assert.equal(single[0].isToday, true)
  assert.equal(single[0].entries.length, 1)
  assert.equal(single[0].entries[0], breakfast)
  assert.deepEqual(single[0].summary, aggregateDailyNutrition([breakfast], '2026-12-05'))

  const multi = groupNutritionLogsByDate([breakfast, lunch, dinner], '2026-12-06')
  assert.deepEqual(multi.map((group) => group.date), ['2026-12-06', '2026-12-05'])
  assert.equal(multi[0].isToday, true)
  assert.equal(multi[1].isToday, false)
  assert.equal(multi[0].entries.length, 2)
  assert.equal(multi[0].entries[0], dinner)
  assert.equal(multi[0].entries[1], lunch)
  assert.deepEqual(multi[0].summary, {
    selectedDate: '2026-12-06',
    entryCount: 2,
    incompleteEntries: 0,
    totals: { calories: 1350.3, protein: 95.5, carbs: 130.3, fat: 38.4 },
    counts: { calories: 2, protein: 2, carbs: 2, fat: 2 },
  })
})

test('groupNutritionLogsByDate keeps zero distinct from missing/negative/non-finite nutrients and handles duplicate/missing/0 IDs', () => {
  const zeroEntry = { id: 0, logDate: '2026-12-06', calories: 0, protein: 0, carbs: 0, fat: 0 }
  const dupStringZero = { id: '0', logDate: '2026-12-06', calories: 999, protein: 99, carbs: 99, fat: 99 }
  const firstNoId = { id: null, logDate: '2026-12-06', calories: 300, protein: -5, carbs: null, fat: NaN }
  const secondNoId = { logDate: '2026-12-06', calories: 150, protein: 20, carbs: Infinity, fat: undefined }
  const missingMacroDay = { id: 8, logDate: '2026-12-04', calories: 500, protein: null, carbs: 0, fat: undefined }

  const input = [firstNoId, dupStringZero, zeroEntry, secondNoId, missingMacroDay]
  const groups = groupNutritionLogsByDate(input, '2026-12-06')

  assert.deepEqual(groups.map((group) => group.date), ['2026-12-06', '2026-12-04'])

  // Same-day order: numeric ID 0 / '0' descending (tie keeps input order: dupStringZero before zeroEntry), then missing IDs in order
  assert.deepEqual(groups[0].entries, [dupStringZero, zeroEntry, firstNoId, secondNoId])
  // Summary reuses aggregateDailyNutrition on the same entries (numeric ID 0 deduplicates '0', while null/missing IDs remain distinct)
  assert.deepEqual(groups[0].summary, aggregateDailyNutrition(groups[0].entries, '2026-12-06'))
  assert.equal(groups[0].summary.entryCount, 3)
  assert.equal(groups[0].summary.incompleteEntries, 2)
  assert.deepEqual(groups[0].summary.totals, { calories: 1449, protein: 119, carbs: 99, fat: 99 })

  // Valid 0 remains 0 while all-missing stays null (never coerced to 0)
  const zeroOnly = groupNutritionLogsByDate([zeroEntry], '2026-12-06')
  assert.deepEqual(zeroOnly[0].summary.totals, { calories: 0, protein: 0, carbs: 0, fat: 0 })

  assert.deepEqual(groups[1].summary.totals, { calories: 500, protein: null, carbs: 0, fat: null })
  assert.equal(groups[1].summary.incompleteEntries, 1)
})

test('groupNutritionLogsByDate places undated and malformed dates in a trailing unavailable group and matches resolveLogDate', () => {
  const legacyValid = { id: 1, logDate: null, measurementDate: '2026-12-05', calories: 200, protein: 10, carbs: 20, fat: 5 }
  const blankFallback = { id: 2, logDate: '   ', measurementDate: '2026-12-05', calories: 300, protein: 15, carbs: 30, fat: 8 }
  const malformedWithLegacy = { id: 9, logDate: '2026-02-30', measurementDate: '2026-12-05', calories: 999, protein: 99, carbs: 99, fat: 99 }
  const invalidTextDate = { id: 4, logDate: 'not-a-date', calories: 120, protein: 5, carbs: 10, fat: 3 }
  const missingDate = { id: null, calories: 80, protein: 4, carbs: 8, fat: 2 }

  const groups = groupNutritionLogsByDate(
    [missingDate, legacyValid, malformedWithLegacy, blankFallback, invalidTextDate],
    '2026-12-05',
  )

  assert.equal(groups.length, 2)
  assert.equal(groups[0].date, '2026-12-05')
  assert.equal(groups[0].isToday, true)
  assert.deepEqual(groups[0].entries, [blankFallback, legacyValid])
  assert.equal(groups[0].summary.totals.calories, 500)

  assert.equal(groups[1].date, null)
  assert.equal(groups[1].isToday, false)
  assert.equal(groups[1].summary, null)
  assert.deepEqual(groups[1].entries, [malformedWithLegacy, invalidTextDate, missingDate])
})

test('groupNutritionLogsByDate preserves stable tie order, handles invalid todayDate, and does not mutate inputs', () => {
  const a = Object.freeze({ id: 'legacy-a', logDate: '2026-12-06', calories: 300, protein: 20, carbs: 30, fat: 10 })
  const b = Object.freeze({ id: null, logDate: '2026-12-06', calories: 400, protein: 25, carbs: 35, fat: 12 })
  const c = Object.freeze({ id: false, logDate: '2026-12-06', calories: 500, protein: 30, carbs: 40, fat: 15 })
  const numZero = Object.freeze({ id: 0, logDate: '2026-12-06', calories: 250, protein: 15, carbs: 25, fat: 8 })
  const input = Object.freeze([a, b, numZero, c])

  const grouped = groupNutritionLogsByDate(input, '2026-02-30')
  assert.equal(grouped.length, 1)
  assert.equal(grouped[0].isToday, false)
  assert.deepEqual(grouped[0].entries, [numZero, a, b, c])
  assert.equal(grouped[0].summary.entryCount, 4)
  assert.deepEqual(input, [a, b, numZero, c])
})

test('groupNutritionLogsByDate uses local calendar date when todayDate is omitted', () => {
  const localToday = formatLocalCalendarDate()
  const groups = groupNutritionLogsByDate([{ id: 1, logDate: localToday, calories: 500, protein: 40, carbs: 50, fat: 15 }])
  assert.equal(groups[0].isToday, true)

  // Run with TZ=America/Los_Angeles and verify omitted todayDate compares against local calendar date
  const script = `
    import assert from 'node:assert/strict';
    import { formatLocalCalendarDate } from './src/utils/dashboardMetrics.js';
    import { groupNutritionLogsByDate } from './src/utils/sectionInsights.js';

    const originalNow = new Date('2026-11-02T06:30:00Z'); // 2026-11-01 22:30 in America/Los_Angeles
    const localDate = formatLocalCalendarDate(originalNow);
    assert.equal(localDate, '2026-11-01');

    const RealDate = Date;
    globalThis.Date = class extends RealDate {
      constructor(...args) {
        super(...(args.length === 0 ? [originalNow.getTime()] : args));
      }
      static now() {
        return originalNow.getTime();
      }
    };

    const groups = groupNutritionLogsByDate([
      { id: 1, logDate: '2026-11-02', calories: 400, protein: 30, carbs: 40, fat: 10 },
      { id: 2, logDate: '2026-11-01', calories: 600, protein: 40, carbs: 50, fat: 20 },
    ]);
    assert.equal(groups[0].date, '2026-11-02');
    assert.equal(groups[0].isToday, false);
    assert.equal(groups[1].date, '2026-11-01');
    assert.equal(groups[1].isToday, true);
  `
  execFileSync(process.execPath, ['--input-type=module', '--eval', script], {
    cwd: new URL('..', import.meta.url),
    env: { ...process.env, TZ: 'America/Los_Angeles' },
  })
})

test('summarizeBodyWeightHistory handles empty, invalid, and single-record inputs safely', () => {
  for (const input of [[], null, undefined, 'bad', 42, {}, [null, 'row', []]]) {
    assert.deepEqual(summarizeBodyWeightHistory(input), {
      latest: null,
      previous: null,
      change: null,
      direction: null,
      totalRecords: 0,
      validDatedCount: 0,
      uniqueDaysCount: 0,
      duplicateDates: [],
      latestIdsByDate: {},
    })
  }

  const singleRecord = { id: 7, logDate: '2026-12-06', weight: 74.2 }
  const single = summarizeBodyWeightHistory([singleRecord])
  assert.deepEqual(single, {
    latest: { id: 7, date: '2026-12-06', day: single.latest.day, weight: 74.2 },
    previous: null,
    change: null,
    direction: null,
    totalRecords: 1,
    validDatedCount: 1,
    uniqueDaysCount: 1,
    duplicateDates: [],
    latestIdsByDate: { '2026-12-06': 7 },
  })
  assert.deepEqual(single.latest, prepareBodyWeightTrend([singleRecord]).latest)

  const mixed = summarizeBodyWeightHistory([null, undefined, 'row', 42, [], singleRecord])
  assert.deepEqual(mixed, single)
})

test('summarizeBodyWeightHistory computes increased, decreased, and stable cross-day changes accurately', () => {
  const increased = summarizeBodyWeightHistory([
    { id: 1, logDate: '2026-12-01', weight: 70.1 },
    { id: 2, logDate: '2026-12-05', weight: 70.2 },
  ])
  assert.equal(increased.latest.weight, 70.2)
  assert.equal(increased.previous.weight, 70.1)
  assert.equal(increased.change, 0.1)
  assert.equal(increased.direction, 'increased')

  const positiveHalfUp = summarizeBodyWeightHistory([
    { id: 1, logDate: '2026-12-01', weight: 74.0 },
    { id: 2, logDate: '2026-12-06', weight: 75.0005 },
  ])
  assert.equal(positiveHalfUp.latest.weight, 75.001)
  assert.equal(positiveHalfUp.previous.weight, 74)
  assert.equal(positiveHalfUp.change, 1.001)
  assert.equal(positiveHalfUp.direction, 'increased')

  const decreased = summarizeBodyWeightHistory([
    { id: 1, logDate: '2026-12-01', weight: 75.0005 },
    { id: 2, logDate: '2026-12-06', weight: 74.0 },
  ])
  assert.equal(decreased.latest.weight, 74)
  assert.equal(decreased.previous.weight, 75.001)
  assert.equal(decreased.change, -1.001)
  assert.equal(decreased.direction, 'decreased')

  const stable = summarizeBodyWeightHistory([
    { id: 1, logDate: '2026-12-01', weight: 72.0004 },
    { id: 2, logDate: '2026-12-06', weight: 71.9996 },
  ])
  assert.equal(stable.latest.weight, 72)
  assert.equal(stable.previous.weight, 72)
  assert.equal(Object.is(stable.change, 0), true)
  assert.equal(stable.direction, 'stable')
})

test('summarizeBodyWeightHistory never compares same-day records, tracks duplicate dates, and matches prepareBodyWeightTrend', () => {
  const sameDayOnly = summarizeBodyWeightHistory([
    { id: 1, logDate: '2026-12-06', weight: 74.0 },
    { id: 2, logDate: '2026-12-06', weight: 75.4 },
    { id: 3, logDate: '2026-12-06', weight: 74.8 },
  ])
  assert.equal(sameDayOnly.latest.id, 3)
  assert.equal(sameDayOnly.latest.weight, 74.8)
  assert.equal(sameDayOnly.previous, null)
  assert.equal(sameDayOnly.change, null)
  assert.equal(sameDayOnly.direction, null)
  assert.equal(sameDayOnly.totalRecords, 3)
  assert.equal(sameDayOnly.validDatedCount, 3)
  assert.equal(sameDayOnly.uniqueDaysCount, 1)
  assert.deepEqual(sameDayOnly.duplicateDates, [{ date: '2026-12-06', count: 3 }])
  assert.deepEqual(sameDayOnly.latestIdsByDate, { '2026-12-06': 3 })

  const unsortedRecords = [
    { id: 1, logDate: '2026-12-01', weight: 75.0005 },
    { id: 4, logDate: '2026-12-06', weight: 76.2 },
    { id: '5', logDate: '2026-12-06', weight: 74.0 },
    { id: 3, logDate: '2026-12-03', weight: 74.5 },
    { id: null, logDate: '2026-12-03', weight: 73.9 },
  ]
  const sortedRecords = sortLogsByDate(unsortedRecords)
  const expectedTrend = prepareBodyWeightTrend(unsortedRecords)
  const fromUnsorted = summarizeBodyWeightHistory(unsortedRecords)
  const fromSorted = summarizeBodyWeightHistory(sortedRecords)

  assert.deepEqual(fromUnsorted, fromSorted)
  assert.deepEqual(fromUnsorted.latest, expectedTrend.latest)
  assert.deepEqual(fromUnsorted.previous, expectedTrend.points.at(-2))
  assert.equal(fromUnsorted.uniqueDaysCount, expectedTrend.points.length)
  assert.deepEqual(fromUnsorted.duplicateDates, [
    { date: '2026-12-06', count: 2 },
    { date: '2026-12-03', count: 2 },
  ])
  assert.deepEqual(fromUnsorted.latestIdsByDate, {
    '2026-12-06': 5,
    '2026-12-03': 3,
    '2026-12-01': 1,
  })
})

test('summarizeBodyWeightHistory handles ID 0, missing/malformed IDs, invalid weights, and legacy/malformed dates cleanly', () => {
  const records = Object.freeze([
    Object.freeze({ id: null, logDate: '2026-12-06', weight: 80.0 }),
    Object.freeze({ id: 0, logDate: '2026-12-06', weight: 74.1234 }),
    Object.freeze({ id: false, logDate: '2026-12-06', weight: 79.0 }),
    Object.freeze({ id: 'legacy-first', logDate: '2026-12-05', weight: 74.6 }),
    Object.freeze({ id: null, logDate: '2026-12-05', weight: 75.8 }), // second valid-weight missing/non-numeric ID on same day -> first wins
    Object.freeze({ id: undefined, logDate: '2026-12-05', weight: null }), // valid date, invalid weight -> counts in totalRecords & duplicateDates
    Object.freeze({ id: {}, logDate: '2026-12-04', weight: 0 }),
    Object.freeze({ id: [], measurementDate: '2026-12-04', weight: -70 }), // legacy valid date, negative weight
    Object.freeze({ id: 10, logDate: null, measurementDate: '2026-12-03', weight: 75.0 }), // legacy valid date + valid weight
    Object.freeze({ id: 11, logDate: '2026-02-30', measurementDate: '2026-12-03', weight: 90.0 }), // explicit malformed logDate -> undated
    Object.freeze({ id: 12, logDate: '2026-12-02', weight: NaN }),
    Object.freeze({ id: 13, logDate: '2026-12-02', weight: Infinity }),
    Object.freeze({ id: 16, logDate: '2026-12-02', weight: -Infinity }),
    Object.freeze({ id: 17, logDate: '2026-12-02', weight: '70' }),
    Object.freeze({ id: 14, logDate: '', weight: 72.0 }), // blank logDate without measurementDate -> undated
    Object.freeze({ id: 15, logDate: 'not-a-date', weight: 71.0 }), // malformed -> undated
  ])

  const summary = summarizeBodyWeightHistory(records)

  assert.equal(summary.latest.id, 0)
  assert.equal(summary.latest.date, '2026-12-06')
  assert.equal(summary.latest.weight, 74.123)

  assert.equal(summary.previous.id, null)
  assert.equal(summary.previous.date, '2026-12-05')
  assert.equal(summary.previous.weight, 74.6)
  assert.deepEqual(summary.previous, prepareBodyWeightTrend(records).points.at(-2))

  assert.equal(summary.change, -0.477)
  assert.equal(summary.direction, 'decreased')

  assert.equal(summary.totalRecords, records.length)
  assert.equal(summary.validDatedCount, 6) // 3 on 2026-12-06, 2 on 2026-12-05, 1 legacy on 2026-12-03
  assert.equal(summary.uniqueDaysCount, 3) // 2026-12-06, 2026-12-05, 2026-12-03
  assert.deepEqual(summary.duplicateDates, [
    { date: '2026-12-06', count: 3 },
    { date: '2026-12-05', count: 3 },
    { date: '2026-12-04', count: 2 },
    { date: '2026-12-02', count: 4 },
  ])
  assert.deepEqual(summary.latestIdsByDate, {
    '2026-12-06': 0,
    '2026-12-05': null,
    '2026-12-03': 10,
  })
  assert.equal('2026-12-02' in summary.latestIdsByDate, false)
})
