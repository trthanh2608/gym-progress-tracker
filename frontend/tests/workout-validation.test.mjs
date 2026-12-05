import assert from 'node:assert/strict'
import test from 'node:test'
import {
  MAX_REPS,
  parseNonNegativeWeightInput,
  parsePositiveIntegerInput,
  validateExerciseSetDraft,
  validateWorkoutCreateDraft,
} from '../src/utils/workoutValidation.js'
import { normalizeWorkoutHistory } from '../src/utils/workoutHistory.js'

test('parsePositiveIntegerInput rejects fractional, zero, negative, empty, and overflow reps', () => {
  for (const invalid of ['', '   ', '2.5', '2.0', '0', '-3', '-1', '1e2', '8abc', 'abc', String(MAX_REPS + 1)]) {
    const result = parsePositiveIntegerInput(invalid)
    assert.equal(result.value, null, `Expected "${invalid}" to be rejected`)
    assert.ok(result.error.length > 0, `Expected error message for "${invalid}"`)
  }
  assert.match(parsePositiveIntegerInput('2.5').error, /whole number/i)
})

test('parsePositiveIntegerInput accepts valid positive integers without truncation', () => {
  for (const [raw, expected] of [['1', 1], ['8', 8], [' 12 ', 12], [String(MAX_REPS), MAX_REPS]]) {
    const result = parsePositiveIntegerInput(raw)
    assert.equal(result.error, '')
    assert.equal(result.value, expected)
  }
})

test('parseNonNegativeWeightInput preserves decimals like 23.5 and rejects negatives', () => {
  assert.equal(parseNonNegativeWeightInput('23.5').value, 23.5)
  assert.equal(parseNonNegativeWeightInput('0').value, 0)
  assert.equal(parseNonNegativeWeightInput('-0.5').value, null)
  assert.equal(parseNonNegativeWeightInput('').value, null)
})

test('validateWorkoutCreateDraft and validateExerciseSetDraft validate all fields cleanly', () => {
  const badWorkout = validateWorkoutCreateDraft({
    exercise: '1',
    workoutDate: '2026-11-16',
    weight: '23.5',
    reps: '2.5',
  })
  assert.equal(badWorkout.payload, null)
  assert.match(badWorkout.errors.reps, /whole number/i)

  const goodWorkout = validateWorkoutCreateDraft({
    exercise: '1',
    workoutDate: '2026-11-16',
    weight: '23.5',
    reps: '12',
  })
  assert.deepEqual(goodWorkout.errors, {})
  assert.deepEqual(goodWorkout.payload, {
    exerciseId: 1,
    workoutDate: '2026-11-16',
    weight: 23.5,
    reps: 12,
  })

  const badSet = validateExerciseSetDraft({ weight: '23.5', reps: '2.5' })
  assert.equal(badSet.payload, null)
  assert.match(badSet.errors.reps, /whole number/i)

  const goodSet = validateExerciseSetDraft({ weight: '23.5', reps: '8' })
  assert.deepEqual(goodSet.payload, { weight: 23.5, reps: 8 })
})

test('normalizeWorkoutHistory preserves 0-set workouts, groups multi-set workouts, and sorts newest first', () => {
  const normalized = normalizeWorkoutHistory([
    { id: 10, exercise: { id: 1, name: 'Squat' }, workoutDate: null, sets: [] },
    {
      id: 11,
      exercise: { id: 2, name: 'Bench Press' },
      workoutDate: '2026-11-15',
      sets: [
        { id: 102, setNumber: 2, weight: 65, reps: 6 },
        { id: 101, setNumber: 1, weight: 60, reps: 8 },
      ],
    },
    {
      id: 12,
      exercise: { id: 3, name: 'Deadlift' },
      workoutDate: '2026-11-16',
      sets: [],
    },
  ])

  assert.deepEqual(normalized.map((w) => w.id), [12, 11, 10])
  assert.deepEqual(normalized[0].sets, [])
  assert.deepEqual(normalized[1].sets.map((s) => s.setNumber), [1, 2])
  assert.equal(normalized[2].workoutDate, 'Date unavailable')
})
