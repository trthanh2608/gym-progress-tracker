import { parseCalendarDay } from './calendarDate.js'

export function parseNumericId(value) {
  if (typeof value === 'number') {
    return Number.isFinite(value) ? value : null
  }
  if (typeof value === 'string') {
    const trimmed = value.trim()
    if (!trimmed) return null
    const parsed = Number(trimmed)
    return Number.isFinite(parsed) ? parsed : null
  }
  return null
}

function datedLog(record) {
  if (parseCalendarDay(record.logDate) !== null) return record
  const hasExplicitLogDate =
    record.logDate !== undefined &&
    record.logDate !== null &&
    (typeof record.logDate !== 'string' || record.logDate.trim() !== '')
  const legacyDate =
    !hasExplicitLogDate && parseCalendarDay(record.measurementDate) !== null ? record.measurementDate : null
  return {
    ...record,
    logDate: legacyDate,
    ...(hasExplicitLogDate ? { measurementDate: null } : {}),
  }
}

export function sortLogsByDate(records) {
  return records.filter(record => record && typeof record === 'object' && !Array.isArray(record))
    .map(datedLog)
    .sort((a, b) => {
      const byDate = (b.logDate ?? '').localeCompare(a.logDate ?? '')
      if (byDate !== 0) return byDate
      // Valid numeric IDs rank ahead of invalid/missing IDs and sort descending;
      // equal or invalid IDs preserve original order.
      const aId = parseNumericId(a.id)
      const bId = parseNumericId(b.id)
      if (aId !== null && bId !== null) return bId - aId
      if (aId !== null) return -1
      if (bId !== null) return 1
      return 0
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
