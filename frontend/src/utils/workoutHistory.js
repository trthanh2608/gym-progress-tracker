import { parseCalendarDay } from './calendarDate.js'

function compareDatesDesc(left, right) {
  const leftDay = parseCalendarDay(left.workoutDate)
  const rightDay = parseCalendarDay(right.workoutDate)
  if (leftDay !== null && rightDay !== null) {
    if (leftDay !== rightDay) return rightDay - leftDay
  } else if (leftDay !== null) {
    return -1
  } else if (rightDay !== null) {
    return 1
  }
  const leftId = Number(left.id)
  const rightId = Number(right.id)
  if (Number.isFinite(leftId) && Number.isFinite(rightId) && leftId !== rightId) {
    return rightId - leftId
  }
  return 0
}

function compareSetsAsc(left, right) {
  const leftNumber = Number.isFinite(left.setNumber) ? left.setNumber : Number.MAX_SAFE_INTEGER
  const rightNumber = Number.isFinite(right.setNumber) ? right.setNumber : Number.MAX_SAFE_INTEGER
  if (leftNumber !== rightNumber) return leftNumber - rightNumber
  const leftId = Number.isFinite(left.id) ? left.id : Number.MAX_SAFE_INTEGER
  const rightId = Number.isFinite(right.id) ? right.id : Number.MAX_SAFE_INTEGER
  return leftId - rightId
}

function normalizeSet(raw, fallbackSetNumber = 1) {
  if (!raw || typeof raw !== 'object') return null
  const id = raw.id ?? raw.exerciseSetId ?? null
  const setNumber = raw.setNumber ?? fallbackSetNumber
  const weight = raw.weight
  const reps = raw.reps
  if (id == null && weight == null && reps == null) return null
  return {
    id,
    setNumber: setNumber ?? 1,
    weight: weight ?? 0,
    reps: reps ?? 0,
  }
}

/**
 * Normalizes /api/workout-logs/history responses into one record per WorkoutLog,
 * supporting both grouped WorkoutLog entries (including 0-set workouts) and legacy flat set rows.
 */
export function normalizeWorkoutHistory(records) {
  if (!Array.isArray(records)) return []

  const byKey = new Map()
  const ordered = []

  records.forEach((item, index) => {
    if (!item || typeof item !== 'object') return

    const workoutId = item.workoutLog?.id ?? item.id ?? null
    const exerciseId = item.exercise?.id ?? item.workoutLog?.exercise?.id ?? null
    const exerciseName =
      item.exerciseName ||
      item.exercise?.name ||
      item.workoutLog?.exercise?.name ||
      'Unknown Exercise'
    const workoutDate = item.workoutDate ?? item.workoutLog?.workoutDate ?? null
    const key = workoutId != null ? `workout-${workoutId}` : `row-${index}`

    let group = byKey.get(key)
    if (!group) {
      group = {
        id: workoutId ?? `workout-${index}`,
        exerciseId,
        exerciseName,
        workoutDate: workoutDate || 'Date unavailable',
        sets: [],
      }
      byKey.set(key, group)
      ordered.push(group)
    }

    if (Array.isArray(item.sets)) {
      item.sets.forEach((rawSet, setIdx) => {
        const normalized = normalizeSet(rawSet, setIdx + 1)
        if (normalized) group.sets.push(normalized)
      })
    } else if (item.exerciseSet && typeof item.exerciseSet === 'object') {
      const normalized = normalizeSet(item.exerciseSet, item.setNumber ?? 1)
      if (normalized) group.sets.push(normalized)
    } else if (
      item.exerciseSetId != null ||
      (item.weight !== undefined && item.weight !== null) ||
      (item.reps !== undefined && item.reps !== null)
    ) {
      const normalized = normalizeSet({
        id: item.exerciseSetId ?? (item.workoutLog != null ? item.id : null),
        setNumber: item.setNumber ?? group.sets.length + 1,
        weight: item.weight,
        reps: item.reps,
      })
      if (normalized) group.sets.push(normalized)
    }
  })

  for (const workout of ordered) {
    workout.sets.sort(compareSetsAsc)
  }
  ordered.sort(compareDatesDesc)
  return ordered
}
