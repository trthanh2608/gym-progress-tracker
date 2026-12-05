import { parseCalendarDay } from './calendarDate.js'

function datedLog(record) {
  if (parseCalendarDay(record.logDate) !== null) return record
  const legacyDate = parseCalendarDay(record.measurementDate) === null ? null : record.measurementDate
  return { ...record, logDate: legacyDate }
}

export function sortLogsByDate(records) {
  return records.filter(record => record && typeof record === 'object' && !Array.isArray(record))
    .map(datedLog)
    .sort((a, b) => {
      const byDate = (b.logDate ?? '').localeCompare(a.logDate ?? '')
      // IDs only break ties for measurements recorded on the same day.
      return byDate || (b.id ?? 0) - (a.id ?? 0)
    })
}

export function isValidBodyWeight(weight) {
  return Number.isFinite(weight) && weight > 0
}

export function bodyWeightLabel(weight) {
  return isValidBodyWeight(weight) ? weight + ' kg' : 'Weight unavailable'
}

function nutritionLabel(value, unit, name) {
  return Number.isFinite(value) && value >= 0 ? value + ' ' + unit : name + ' unavailable'
}

export function nutritionLabels({ calories, protein, carbs, fat }) {
  return [
    nutritionLabel(calories, 'kcal', 'Calories'),
    nutritionLabel(protein, 'g protein', 'Protein'),
    nutritionLabel(carbs, 'g carbs', 'Carbs'),
    nutritionLabel(fat, 'g fat', 'Fat'),
  ]
}
