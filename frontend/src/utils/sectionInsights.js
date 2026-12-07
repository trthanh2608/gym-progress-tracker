import { parseCalendarDay } from './calendarDate.js'
import {
  aggregateDailyNutrition,
  formatLocalCalendarDate,
  formatMetricValue,
  prepareBodyWeightTrend,
  resolveLogDate,
} from './dashboardMetrics.js'
import { isValidBodyWeight, sortLogsByDate } from './logMeasurements.js'

function isRecordObject(value) {
  return Boolean(value) && typeof value === 'object' && !Array.isArray(value)
}

/**
 * Group nutrition log records by calendar date in descending chronological order.
 * Preserves original record references inside each group and appends an undated
 * group at the end when records have missing, blank, or malformed dates.
 *
 * @param {Array<object>} records
 * @param {string} [todayDate]
 * @returns {Array<{ date: string | null, isToday: boolean, entries: Array<object>, summary: object | null }>}
 */
export function groupNutritionLogsByDate(records, todayDate) {
  if (!Array.isArray(records) || records.length === 0) {
    return []
  }

  const normalizedToday =
    todayDate === undefined
      ? formatLocalCalendarDate()
      : parseCalendarDay(todayDate) !== null
        ? todayDate
        : ''

  // Wrap original records so sortLogsByDate applies shared date/ID sorting without
  // cloning away original record references or altering legacy date properties.
  const wrapped = records
    .filter(isRecordObject)
    .map((record) => ({
      id: record.id,
      logDate: record.logDate,
      measurementDate: record.measurementDate,
      record,
    }))

  if (wrapped.length === 0) {
    return []
  }

  const sorted = sortLogsByDate(wrapped)
  const groupsByDate = new Map()
  const undatedEntries = []

  for (const item of sorted) {
    const original = item.record
    const date = resolveLogDate(original)
    if (date === null) {
      undatedEntries.push(original)
      continue
    }

    let bucket = groupsByDate.get(date)
    if (!bucket) {
      bucket = []
      groupsByDate.set(date, bucket)
    }
    bucket.push(original)
  }

  const datedGroups = [...groupsByDate.entries()]
    .sort(([aDate], [bDate]) => parseCalendarDay(bDate) - parseCalendarDay(aDate))
    .map(([date, entries]) => ({
      date,
      isToday: Boolean(normalizedToday) && date === normalizedToday,
      entries,
      summary: aggregateDailyNutrition(entries, date),
    }))

  if (undatedEntries.length > 0) {
    datedGroups.push({
      date: null,
      isToday: false,
      entries: undatedEntries,
      summary: null,
    })
  }

  return datedGroups
}

/**
 * Summarize body weight history using Dashboard's daily representative point semantics.
 * Compares the latest valid dated day against the immediately preceding valid dated day
 * and exposes duplicate-date counts plus selected representative IDs per date.
 *
 * @param {Array<object>} records
 * @returns {{
 *   latest: { id: number | null, date: string, day: number, weight: number } | null,
 *   previous: { id: number | null, date: string, day: number, weight: number } | null,
 *   change: number | null,
 *   direction: 'increased' | 'decreased' | 'stable' | null,
 *   totalRecords: number,
 *   validDatedCount: number,
 *   uniqueDaysCount: number,
 *   duplicateDates: Array<{ date: string, count: number }>,
 *   latestIdsByDate: Record<string, number | null>
 * }}
 */
export function summarizeBodyWeightHistory(records) {
  const list = Array.isArray(records) ? records.filter(isRecordObject) : []
  const trend = prepareBodyWeightTrend(list)
  const latest = trend.latest
  const previous = trend.points.length > 1 ? trend.points.at(-2) : null
  const change = latest && previous ? formatMetricValue(latest.weight - previous.weight) : null

  let direction = null
  if (change !== null) {
    if (change > 0) {
      direction = 'increased'
    } else if (change < 0) {
      direction = 'decreased'
    } else {
      direction = 'stable'
    }
  }

  let validDatedCount = 0
  const countsByDate = new Map()

  for (const record of list) {
    const date = resolveLogDate(record)
    if (date === null) continue

    countsByDate.set(date, (countsByDate.get(date) ?? 0) + 1)
    if (isValidBodyWeight(record.weight)) {
      validDatedCount += 1
    }
  }

  const duplicateDates = [...countsByDate.entries()]
    .filter(([, count]) => count >= 2)
    .sort(([aDate], [bDate]) => parseCalendarDay(bDate) - parseCalendarDay(aDate))
    .map(([date, count]) => ({ date, count }))

  const latestIdsByDate = {}
  for (let index = trend.points.length - 1; index >= 0; index -= 1) {
    const point = trend.points[index]
    latestIdsByDate[point.date] = point.id
  }

  return {
    latest,
    previous,
    change,
    direction,
    totalRecords: list.length,
    validDatedCount,
    uniqueDaysCount: trend.points.length,
    duplicateDates,
    latestIdsByDate,
  }
}
