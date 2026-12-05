export const millisecondsPerDay = 86_400_000
const datePattern = /^(\d{4})-(\d{2})-(\d{2})$/

export function calendarDate(year, month, day) {
  const date = new Date(0)
  date.setUTCFullYear(year, month - 1, day)
  return date
}

export function parseCalendarDay(value) {
  const match = typeof value === 'string' ? datePattern.exec(value) : null
  if (!match) return null
  const [year, month, day] = match.slice(1).map(Number)
  const date = calendarDate(year, month, day)
  if (date.getUTCFullYear() !== year || date.getUTCMonth() + 1 !== month || date.getUTCDate() !== day) {
    return null
  }
  return date.getTime() / millisecondsPerDay
}
