import barbellBackSquat from '../assets/exercises/barbell-back-squat.jpg'
import romanianDeadlift from '../assets/exercises/romanian-deadlift.jpg'
import barbellBenchPress from '../assets/exercises/barbell-bench-press.jpg'
import dumbbellShoulderPress from '../assets/exercises/dumbbell-shoulder-press.jpg'
import latPulldown from '../assets/exercises/lat-pulldown.jpg'
import seatedCableRow from '../assets/exercises/seated-cable-row.jpg'
import dumbbellBicepsCurl from '../assets/exercises/dumbbell-biceps-curl.jpg'
import cableTricepsPushdown from '../assets/exercises/cable-triceps-pushdown.jpg'
import cableCrunch from '../assets/exercises/cable-crunch.jpg'

const EXERCISE_IMAGES = {
  'barbell back squat': barbellBackSquat,
  'squat': barbellBackSquat,
  'back squat': barbellBackSquat,
  'romanian deadlift': romanianDeadlift,
  'deadlift': romanianDeadlift,
  'rdl': romanianDeadlift,
  'barbell bench press': barbellBenchPress,
  'bench press': barbellBenchPress,
  'bench': barbellBenchPress,
  'dumbbell shoulder press': dumbbellShoulderPress,
  'shoulder press': dumbbellShoulderPress,
  'overhead press': dumbbellShoulderPress,
  'lat pulldown': latPulldown,
  'seated cable row': seatedCableRow,
  'cable row': seatedCableRow,
  'dumbbell biceps curl': dumbbellBicepsCurl,
  'biceps curl': dumbbellBicepsCurl,
  'bicep curl': dumbbellBicepsCurl,
  'cable triceps pushdown': cableTricepsPushdown,
  'triceps pushdown': cableTricepsPushdown,
  'tricep pushdown': cableTricepsPushdown,
  'cable crunch': cableCrunch,
}

export function getExerciseImage(exerciseName) {
  if (typeof exerciseName !== 'string') return null
  const normalized = exerciseName.trim().toLowerCase().replace(/\s+/g, ' ')
  if (!normalized) return null
  return Object.hasOwn(EXERCISE_IMAGES, normalized) ? EXERCISE_IMAGES[normalized] : null
}
