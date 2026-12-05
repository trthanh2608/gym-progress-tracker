import { parseCalendarDay } from './calendarDate.js'
import { parseDecimalInput } from './decimalInput.js'

export const MAX_REPS = 2_147_483_647

const positiveIntegerPattern = /^\d+$/

export const exerciseSetFields = [
  { name: 'weight', label: 'Weight (kg)', type: 'number', min: '0', step: 'any', inputMode: 'decimal' },
  { name: 'reps', label: 'Reps', type: 'number', min: '1', max: String(MAX_REPS), step: '1', inputMode: 'numeric' },
]

export function parsePositiveIntegerInput(raw, label = 'Reps') {
  const input = String(raw ?? '').trim()
  if (!input) {
    return { value: null, error: `${label} is required.` }
  }
  if (!positiveIntegerPattern.test(input)) {
    if (/^[+-]?\d*\.\d+$/.test(input) || /^[+-]?\d+\.$/.test(input)) {
      return { value: null, error: `${label} must be a whole number (decimals are not allowed).` }
    }
    return { value: null, error: `${label} must be a whole number greater than 0.` }
  }
  const value = Number(input)
  if (!Number.isSafeInteger(value) || value <= 0) {
    return { value: null, error: `${label} must be a whole number greater than 0.` }
  }
  if (value > MAX_REPS) {
    return { value: null, error: `${label} must be ${MAX_REPS} or less.` }
  }
  return { value, error: '' }
}

export function parseNonNegativeWeightInput(raw) {
  const input = String(raw ?? '').trim()
  if (!input) {
    return { value: null, error: 'Weight is required.' }
  }
  const value = parseDecimalInput(input)
  if (value === null || value < 0) {
    return { value: null, error: 'Enter a finite weight of 0 kg or greater.' }
  }
  return { value, error: '' }
}

export function validateExerciseSetDraft(draft) {
  const errors = {}
  const weightResult = parseNonNegativeWeightInput(draft?.weight)
  const repsResult = parsePositiveIntegerInput(draft?.reps, 'Reps')
  if (weightResult.error) errors.weight = weightResult.error
  if (repsResult.error) errors.reps = repsResult.error
  return {
    errors,
    payload: Object.keys(errors).length === 0
      ? { weight: weightResult.value, reps: repsResult.value }
      : null,
  }
}

export function validateWorkoutCreateDraft(draft) {
  const errors = {}
  const exerciseResult = parsePositiveIntegerInput(draft?.exercise, 'Exercise')
  const workoutDate = String(draft?.workoutDate ?? '').trim()
  const weightResult = parseNonNegativeWeightInput(draft?.weight)
  const repsResult = parsePositiveIntegerInput(draft?.reps, 'Reps')

  if (!String(draft?.exercise ?? '').trim()) {
    errors.exercise = 'Please select an exercise.'
  } else if (exerciseResult.error) {
    errors.exercise = 'Please select a valid exercise.'
  }

  if (!workoutDate) {
    errors.workoutDate = 'Workout date is required.'
  } else if (parseCalendarDay(workoutDate) === null) {
    errors.workoutDate = 'Enter a valid calendar date.'
  }

  if (weightResult.error) errors.weight = weightResult.error
  if (repsResult.error) errors.reps = repsResult.error

  return {
    errors,
    payload: Object.keys(errors).length === 0
      ? {
          exerciseId: exerciseResult.value,
          workoutDate,
          weight: weightResult.value,
          reps: repsResult.value,
        }
      : null,
  }
}
