const millisecondsPerDay = 86_400_000
const datePattern = /^(\d{4})-(\d{2})-(\d{2})$/
const fullDateFormat = new Intl.DateTimeFormat('en', { dateStyle: 'long', timeZone: 'UTC' })
const tickDateFormat = new Intl.DateTimeFormat('en', {
  month: 'short', day: 'numeric', year: 'numeric', timeZone: 'UTC',
})
const weightTickFormat = new Intl.NumberFormat('en', { maximumFractionDigits: 2 })
const largeWeightTickFormat = new Intl.NumberFormat('en', {
  notation: 'scientific', maximumSignificantDigits: 4,
})

function calendarDate(year, month, day) {
  const date = new Date(0)
  date.setUTCFullYear(year, month - 1, day)
  return date
}

function parseCalendarDay(value) {
  const match = typeof value === 'string' ? datePattern.exec(value) : null
  if (!match) return null
  const [year, month, day] = match.slice(1).map(Number)
  const date = calendarDate(year, month, day)
  if (date.getUTCFullYear() !== year || date.getUTCMonth() + 1 !== month || date.getUTCDate() !== day) {
    return null
  }
  return date.getTime() / millisecondsPerDay
}

export function formatProgressDate(day) {
  return fullDateFormat.format(day * millisecondsPerDay)
}

export function aggregateProgress(records) {
  const byDay = new Map()
  for (const record of Array.isArray(records) ? records : []) {
    const day = parseCalendarDay(record?.date)
    if (day === null || !Number.isFinite(record.weight) || record.weight < 0) continue

    const { date, weight } = record
    const reps = Number.isInteger(record.reps) && record.reps > 0 ? record.reps : null
    const previous = byDay.get(day)
    // For equal weights, prefer more reps. A known rep count beats a missing one.
    if (!previous || weight > previous.weight || (weight === previous.weight && (reps ?? 0) > (previous.reps ?? 0))) {
      byDay.set(day, { date, day, weight, reps })
    }
  }
  return [...byDay.values()].sort((a, b) => a.day - b.day)
}

export function filterProgress(points, days, now = new Date()) {
  if (days === null) return points

  // Start with the user's local date, then compare whole calendar days independent of DST.
  const today = calendarDate(now.getFullYear(), now.getMonth() + 1, now.getDate()).getTime() / millisecondsPerDay
  const firstDay = today - days + 1
  return points.filter(point => point.day >= firstDay && point.day <= today)
}

function weightAxis(points) {
  let lightest = points[0].weight
  let heaviest = lightest
  for (const { weight } of points) {
    lightest = Math.min(lightest, weight)
    heaviest = Math.max(heaviest, weight)
  }

  const padding = Math.max(0.5, (heaviest - lightest) * 0.1, heaviest * 0.02)
  const min = Math.max(0, lightest - padding)
  const max = Math.min(Number.MAX_VALUE, heaviest + padding)
  const roughStep = (max - min) / 4
  const magnitude = 10 ** Math.floor(Math.log10(roughStep))
  const interval = [1, 2, 2.5, 5, 10].find(factor => factor >= roughStep / magnitude) ?? 10
  const step = interval * magnitude
  const first = Math.floor(min / step)
  const last = Math.ceil(max / step)
  const bottom = first * step
  const top = Math.min(Number.MAX_VALUE, last * step)
  const ticks = []
  for (let index = first; index <= last; index++) {
    const value = index * step
    if (value > top) break
    const formatter = value >= 10_000 ? largeWeightTickFormat : weightTickFormat
    ticks.push({ value, label: formatter.format(value) })
  }
  return { bottom, top, ticks }
}

export function layoutProgress(points, width) {
  if (points.length === 0) return null

  const { bottom, top, ticks } = weightAxis(points)
  const axisWidth = Math.max(42, ...ticks.map(tick => tick.label.length * 8 + 12))
  const height = 230
  const plotTop = 25
  const plotBottom = height - 28
  const padding = 46
  const plotWidth = Math.max(width - axisWidth, padding * 2 + (points.length - 1) * 28)
  const interval = (plotWidth - padding * 2) / Math.max(1, points.length - 1)
  const y = weight => plotBottom - ((weight - bottom) / (top - bottom)) * (plotBottom - plotTop)
  const markers = points.map((point, index) => ({
    ...point,
    x: points.length === 1 ? plotWidth / 2 : padding + index * interval,
    y: y(point.weight),
  }))

  // Space date labels by their pixel positions, reserving room for the final date.
  const dateTicks = []
  const newest = markers.at(-1)
  let nextLabelX = 0
  for (const marker of markers) {
    if (marker === newest || (marker.x >= nextLabelX && newest.x - marker.x >= 92)) {
      dateTicks.push({ x: marker.x, label: tickDateFormat.format(marker.day * millisecondsPerDay) })
      nextLabelX = marker.x + 92
    }
  }

  return {
    axisWidth, plotWidth, height, plotTop, plotBottom, markers, dateTicks,
    weightTicks: ticks.map(tick => ({ ...tick, y: y(tick.value) })),
  }
}
