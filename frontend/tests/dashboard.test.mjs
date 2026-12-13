import assert from 'node:assert/strict'
import test from 'node:test'
import { getWorkoutLogs } from '../src/services/api.js'
import { bodyWeightLabel, nutritionLabels, sortLogsByDate } from '../src/utils/logMeasurements.js'

test('workout count data uses the owner-scoped workout collection and never requests sets', async t => {
  const workouts = [{ id: 1, workoutDate: '2026-11-17' }, { id: 2, workoutDate: '2026-11-17' }]
  const session = new AbortController()
  const fetch = t.mock.method(globalThis, 'fetch', async () => Response.json(workouts))
  assert.deepEqual(await getWorkoutLogs({ signal: session.signal }), workouts)
  assert.equal(fetch.mock.callCount(), 1)
  const [url, options] = fetch.mock.calls[0].arguments
  assert.equal(url, '/api/workout-logs')
  assert.equal(options.credentials, 'include')
  assert.equal(options.cache, 'no-store')
  assert.equal(options.signal.aborted, false)
  session.abort()
  assert.equal(options.signal.aborted, true)
})

test('measurement dates take priority over IDs and a higher ID breaks same-day ties', () => {
  const logs = [
    { id: 45, logDate: '2026-11-02' },
    { id: 3, logDate: '2026-11-16' },
    { id: 6, logDate: '2026-11-16' },
    { id: 50, logDate: '2026-11-09' },
  ]
  assert.deepEqual(sortLogsByDate(logs).map(log => log.id), [6, 3, 50, 45])
  assert.deepEqual(logs.map(log => log.id), [45, 3, 6, 50], 'does not mutate API records')
})

test('a valid legacy date is supported and invalid, null, and missing dates sort last', () => {
  const logs = [
    null, { id: 6, logDate: '2026-02-30' },
    { id: 5, logDate: null, measurementDate: '2026-11-16' },
    { id: 7 }, { id: 4, logDate: '2026-11-15' },
  ]
  const sorted = sortLogsByDate(logs)
  assert.deepEqual(sorted.map(log => log.id), [5, 4, 7, 6])
  assert.equal(sorted[0].logDate, '2026-11-16')
  assert.equal(sorted.at(-1).logDate, null)
  assert.deepEqual(sortLogsByDate([]), [])
})

test('measurement labels preserve decimals and genuine zeroes and never substitute for invalid values', () => {
  assert.equal(bodyWeightLabel(72.35), '72.35 kg')
  assert.equal(bodyWeightLabel(null), 'Weight unavailable')
  assert.equal(bodyWeightLabel(0), 'Weight unavailable')
  assert.deepEqual(nutritionLabels({ calories: 2143.75, protein: 120.25, carbs: 0, fat: 57.6 }), [
    '2143.75 kcal', '120.25 g protein', '0 g carbs', '57.6 g fat',
  ])
  assert.deepEqual(nutritionLabels({ calories: null, protein: Infinity, carbs: NaN, fat: -1 }), [
    'Calories unavailable', 'Protein unavailable', 'Carbs unavailable', 'Fat unavailable',
  ])
})
