import { parseCalendarDay } from './calendarDate.js'

export const nutritionFields = [
  { name: 'logDate', label: 'Date', type: 'date' },
  { name: 'calories', label: 'Calories (kcal)', type: 'number' },
  { name: 'protein', label: 'Protein (g)', type: 'number' },
  { name: 'carbs', label: 'Carbs (g)', type: 'number' },
  { name: 'fat', label: 'Fat (g)', type: 'number' },
]

const decimalPattern = /^-?(?:\d+\.?\d*|\.\d+)(?:e[+-]?\d+)?$/i

export function nutritionDraft(entry) {
  return Object.fromEntries(nutritionFields.map(({ name }) => [name, String(entry[name] ?? '')]))
}

export function validateNutritionDraft(draft) {
  const payload = {}
  const errors = {}

  for (const { name, label, type } of nutritionFields) {
    const value = draft[name]?.trim() ?? ''
    if (!value) {
      errors[name] = label.split(' (')[0] + ' is required.'
    } else if (type === 'date') {
      if (parseCalendarDay(value) === null) errors[name] = 'Enter a valid calendar date.'
      else payload[name] = value
    } else {
      const number = Number(value)
      if (!decimalPattern.test(value) || !Number.isFinite(number) || number < 0) {
        errors[name] = 'Enter a finite number greater than or equal to 0.'
      } else {
        payload[name] = number
      }
    }
  }

  return { errors, payload: Object.keys(errors).length === 0 ? payload : null }
}
