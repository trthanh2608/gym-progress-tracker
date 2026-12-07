import { parseCalendarDay } from './calendarDate.js'
import { parseDecimalInput } from './decimalInput.js'
import { isValidBodyWeight } from './logMeasurements.js'

export const bodyWeightFields = [
  { name: 'logDate', label: 'Measurement date', type: 'date' },
  { name: 'weight', label: 'Weight (kg)', type: 'number' },
]

export function bodyWeightDraft(entry) {
  return {
    logDate: parseCalendarDay(entry.logDate) === null ? '' : entry.logDate,
    weight: isValidBodyWeight(entry.weight) ? String(entry.weight) : '',
  }
}

export function validateBodyWeightDraft(draft) {
  const logDate = draft.logDate?.trim() ?? ''
  const input = draft.weight?.trim() ?? ''
  const weight = parseDecimalInput(input)
  const errors = {}

  if (!logDate) errors.logDate = 'Measurement date is required.'
  else if (parseCalendarDay(logDate) === null) errors.logDate = 'Enter a valid calendar date.'
  if (!input) errors.weight = 'Weight is required.'
  else if (!isValidBodyWeight(weight)) errors.weight = 'Enter a finite weight greater than 0 kg.'

  return { errors, payload: Object.keys(errors).length === 0 ? { logDate, weight } : null }
}
