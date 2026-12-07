import { calendarDate, millisecondsPerDay, parseCalendarDay } from './calendarDate.js'
import { isValidBodyWeight, parseNumericId } from './logMeasurements.js'

export { parseNumericId }

const fullDateFormat = new Intl.DateTimeFormat('en', { dateStyle: 'long', timeZone: 'UTC' })
const tickDateFormat = new Intl.DateTimeFormat('en', {
  month: 'short',
  day: 'numeric',
  year: 'numeric',
  timeZone: 'UTC',
})
const numberFormat = new Intl.NumberFormat('en', { maximumFractionDigits: 2 })
const largeWeightFormat = new Intl.NumberFormat('en', {
  notation: 'scientific',
  maximumSignificantDigits: 4,
})

function padTwo(value) {
  return String(value).padStart(2, '0')
}

function normalizeRecordIdKey(value) {
  const numeric = parseNumericId(value)
  if (numeric !== null) {
    return `num:${numeric}`
  }
  if (typeof value === 'string') {
    const trimmed = value.trim()
    return trimmed ? `str:${trimmed}` : null
  }
  return null
}

export function formatLocalCalendarDate(date = new Date()) {
  if (!(date instanceof Date) || Number.isNaN(date.getTime())) {
    return ''
  }
  return `${date.getFullYear()}-${padTwo(date.getMonth() + 1)}-${padTwo(date.getDate())}`
}

export function getLocalWeekBounds(now = new Date()) {
  const todayDate = formatLocalCalendarDate(now)
  const todayDay = calendarDate(now.getFullYear(), now.getMonth() + 1, now.getDate()).getTime() / millisecondsPerDay
  // Local weekday index where Monday = 0 ... Sunday = 6 (UTC day of local calendar date matches local day of week).
  const utcDay = new Date(todayDay * millisecondsPerDay).getUTCDay()
  const daysSinceMonday = (utcDay + 6) % 7
  const startDay = todayDay - daysSinceMonday
  const endDay = startDay + 6
  return { startDay, endDay, todayDay, todayDate }
}

export function formatMetricValue(value) {
  if (!Number.isFinite(value)) return null
  if (value === 0) return 0
  const abs = Math.abs(value)
  if (abs >= 1e12) return value
  if (abs < 1e-4) return 0
  const [mantissa, expStr] = abs.toExponential().split('e')
  const shifted = Number(`${mantissa}e${Number(expStr) + 3}`)
  const rounded = Math.sign(value) * Math.round(shifted) / 1000
  return Object.is(rounded, -0) ? 0 : rounded
}

export function formatChartDate(day) {
  return fullDateFormat.format(day * millisecondsPerDay)
}

export function resolveLogDate(record) {
  if (!record || typeof record !== 'object' || Array.isArray(record)) return null

  const hasExplicitLogDate =
    record.logDate !== undefined &&
    record.logDate !== null &&
    (typeof record.logDate !== 'string' || record.logDate.trim() !== '')

  if (hasExplicitLogDate) {
    return parseCalendarDay(record.logDate) !== null ? record.logDate : null
  }

  return parseCalendarDay(record.measurementDate) !== null ? record.measurementDate : null
}

function isNonNegativeMetric(value) {
  return Number.isFinite(value) && value >= 0
}

export function getAvailableNutritionDates(records) {
  const uniqueDates = new Set()
  for (const record of Array.isArray(records) ? records : []) {
    const date = resolveLogDate(record)
    if (date) uniqueDates.add(date)
  }
  return [...uniqueDates].sort((a, b) => b.localeCompare(a))
}

export function aggregateDailyNutrition(records, selectedDate) {
  const validTarget = parseCalendarDay(selectedDate) !== null ? selectedDate : ''
  const seenIds = new Set()
  const sums = { calories: 0, protein: 0, carbs: 0, fat: 0 }
  const counts = { calories: 0, protein: 0, carbs: 0, fat: 0 }
  let entryCount = 0
  let incompleteEntries = 0

  if (validTarget) {
    for (const record of Array.isArray(records) ? records : []) {
      const date = resolveLogDate(record)
      if (date !== validTarget) continue
      const idKey = normalizeRecordIdKey(record.id)
      if (idKey !== null) {
        if (seenIds.has(idKey)) continue
        seenIds.add(idKey)
      }

      entryCount += 1
      let recordMissingField = false
      for (const field of ['calories', 'protein', 'carbs', 'fat']) {
        if (isNonNegativeMetric(record[field])) {
          sums[field] += record[field]
          counts[field] += 1
        } else {
          recordMissingField = true
        }
      }
      if (recordMissingField) {
        incompleteEntries += 1
      }
    }
  }

  return {
    selectedDate: validTarget,
    entryCount,
    incompleteEntries,
    totals: {
      calories: counts.calories > 0 ? formatMetricValue(sums.calories) : null,
      protein: counts.protein > 0 ? formatMetricValue(sums.protein) : null,
      carbs: counts.carbs > 0 ? formatMetricValue(sums.carbs) : null,
      fat: counts.fat > 0 ? formatMetricValue(sums.fat) : null,
    },
    counts,
  }
}

export function prepareBodyWeightTrend(records) {
  const byDay = new Map()

  for (const record of Array.isArray(records) ? records : []) {
    const date = resolveLogDate(record)
    const day = date ? parseCalendarDay(date) : null
    if (day === null || !isValidBodyWeight(record?.weight)) continue

    const id = parseNumericId(record.id)
    const existing = byDay.get(day)
    // Prefer higher numeric ID on same-day measurements; preserve first/newest-sorted on equal or missing IDs.
    if (!existing || (id !== null && (existing.id === null || id > existing.id))) {
      byDay.set(day, {
        id,
        date,
        day,
        weight: formatMetricValue(record.weight),
      })
    }
  }

  const points = [...byDay.values()].sort((a, b) => a.day - b.day)
  if (points.length === 0) {
    return {
      points: [],
      latest: null,
      earliest: null,
      delta: null,
      minWeight: null,
      maxWeight: null,
    }
  }

  let minWeight = points[0].weight
  let maxWeight = points[0].weight
  for (const point of points) {
    minWeight = Math.min(minWeight, point.weight)
    maxWeight = Math.max(maxWeight, point.weight)
  }

  const earliest = points[0]
  const latest = points.at(-1)
  const delta = points.length > 1 ? formatMetricValue(latest.weight - earliest.weight) : null

  return {
    points,
    latest,
    earliest,
    delta,
    minWeight,
    maxWeight,
  }
}

function computeWeightAxis(points) {
  let lightest = points[0].weight
  let heaviest = lightest
  for (const { weight } of points) {
    lightest = Math.min(lightest, weight)
    heaviest = Math.max(heaviest, weight)
  }

  const padding = Math.max(0.5, (heaviest - lightest) * 0.15, heaviest * 0.015)
  const min = Math.max(0, lightest - padding)
  const max = Math.min(Number.MAX_VALUE, heaviest + padding)
  const roughStep = Math.max(1e-6, (max - min) / 4)
  const magnitude = 10 ** Math.floor(Math.log10(roughStep))
  const interval = [1, 2, 2.5, 5, 10].find((factor) => factor >= roughStep / magnitude) ?? 10
  const step = interval * magnitude
  const first = Math.floor(min / step)
  const last = Math.ceil(max / step)
  const bottom = Math.max(0, first * step)
  const top = Math.min(Number.MAX_VALUE, Math.max(bottom + step, last * step))

  const ticks = []
  for (let index = first; index <= last; index++) {
    const value = index * step
    if (value < bottom - 1e-9 || value > top + 1e-9) continue
    const formatter = value >= 10_000 ? largeWeightFormat : numberFormat
    ticks.push({ value, label: formatter.format(value) })
  }
  return { bottom, top, ticks }
}

export function layoutBodyWeightChart(points, width) {
  if (!Array.isArray(points) || points.length === 0) return null

  const { bottom, top, ticks } = computeWeightAxis(points)
  const axisWidth = Math.max(44, ...ticks.map((tick) => tick.label.length * 8 + 14))
  const height = 220
  const plotTop = 24
  const plotBottom = height - 28
  const padding = 44
  const safeWidth = Number.isFinite(width) && width > 0 ? width : 520
  const plotWidth = Math.max(safeWidth - axisWidth, padding * 2 + (points.length - 1) * 32)
  const interval = (plotWidth - padding * 2) / Math.max(1, points.length - 1)
  const y = (weight) => plotBottom - ((weight - bottom) / (top - bottom)) * (plotBottom - plotTop)

  const markers = points.map((point, index) => ({
    ...point,
    x: points.length === 1 ? plotWidth / 2 : padding + index * interval,
    y: y(point.weight),
  }))

  const dateTicks = []
  const newest = markers.at(-1)
  let nextLabelX = 0
  for (const marker of markers) {
    if (marker === newest || (marker.x >= nextLabelX && newest.x - marker.x >= 92)) {
      dateTicks.push({
        x: marker.x,
        label: tickDateFormat.format(marker.day * millisecondsPerDay),
      })
      nextLabelX = marker.x + 92
    }
  }

  return {
    axisWidth,
    plotWidth,
    height,
    plotTop,
    plotBottom,
    markers,
    dateTicks,
    weightTicks: ticks.map((tick) => ({ ...tick, y: y(tick.value) })),
  }
}

export function summarizeWorkouts(workouts, workoutHistory, now = new Date()) {
  const { startDay, endDay } = getLocalWeekBounds(now)
  const seenWorkoutKeys = new Set()
  const uniqueTrainingDays = new Set()
  const weeklyTrainingDays = new Set()
  let totalLogs = 0
  let logsThisWeek = 0

  for (const record of Array.isArray(workouts) ? workouts : []) {
    if (!record || typeof record !== 'object' || Array.isArray(record)) continue
    const workoutKey = normalizeRecordIdKey(record.id)
    if (workoutKey !== null) {
      if (seenWorkoutKeys.has(workoutKey)) continue
      seenWorkoutKeys.add(workoutKey)
    }

    totalLogs += 1
    const day = parseCalendarDay(record.workoutDate)
    if (day !== null) {
      uniqueTrainingDays.add(day)
      if (day >= startDay && day <= endDay) {
        logsThisWeek += 1
        weeklyTrainingDays.add(day)
      }
    }
  }

  const seenHistoryKeys = new Set()
  const seenSetKeys = new Set()
  let totalSets = 0
  let setsThisWeek = 0
  const activityCandidates = []

  const historyList = Array.isArray(workoutHistory) ? workoutHistory : []
  historyList.forEach((workout, index) => {
    if (!workout || typeof workout !== 'object' || Array.isArray(workout)) return
    const historyKey = normalizeRecordIdKey(workout.id)
    if (historyKey !== null) {
      if (seenHistoryKeys.has(historyKey)) return
      seenHistoryKeys.add(historyKey)
    }

    const day = parseCalendarDay(workout.workoutDate)
    const inThisWeek = day !== null && day >= startDay && day <= endDay
    const sets = Array.isArray(workout.sets) ? workout.sets : []
    let workoutSetCount = 0

    for (const set of sets) {
      if (!set || typeof set !== 'object' || Array.isArray(set)) continue
      const setKey = normalizeRecordIdKey(set.id ?? set.exerciseSetId)
      if (setKey !== null) {
        if (seenSetKeys.has(setKey)) continue
        seenSetKeys.add(setKey)
      }
      workoutSetCount += 1
      totalSets += 1
      if (inThisWeek) {
        setsThisWeek += 1
      }
    }

    activityCandidates.push({
      id: workout.id ?? null,
      numericId: parseNumericId(workout.id),
      day,
      index,
      exerciseName: workout.exerciseName || workout.exercise?.name || 'Unknown Exercise',
      workoutDate: day !== null ? workout.workoutDate : 'Date unavailable',
      setCount: workoutSetCount,
    })
  })

  activityCandidates.sort((a, b) => {
    if (a.day !== null && b.day !== null && a.day !== b.day) {
      return b.day - a.day
    }
    if (a.day !== null && b.day === null) return -1
    if (a.day === null && b.day !== null) return 1

    if (a.numericId !== null && b.numericId !== null && a.numericId !== b.numericId) {
      return b.numericId - a.numericId
    }
    if (a.numericId !== null && b.numericId === null) return -1
    if (a.numericId === null && b.numericId !== null) return 1

    return a.index - b.index
  })

  const recentActivity = activityCandidates.slice(0, 5).map(({ id, exerciseName, workoutDate, setCount }) => ({
    id,
    exerciseName,
    workoutDate,
    setCount,
  }))

  return {
    totalLogs,
    logsThisWeek,
    totalTrainingDays: uniqueTrainingDays.size,
    trainingDaysThisWeek: weeklyTrainingDays.size,
    totalSets,
    setsThisWeek,
    recentActivity,
  }
}
