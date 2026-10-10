const API_BASE_URL = 'http://localhost:8080/api'

export async function getExercises() {
  const response = await fetch(`${API_BASE_URL}/exercises`)

  if (!response.ok) {
    throw new Error(
      `Failed to fetch exercises: ${response.status} ${response.statusText}`,
    )
  }

  return response.json()
}

export async function createWorkoutLog(workoutLog) {
  const response = await fetch(`${API_BASE_URL}/workout-logs`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(workoutLog),
  })

  if (!response.ok) {
    throw new Error(
      `Failed to create workout log: ${response.status} ${response.statusText}`,
    )
  }

  return response.json()
}

export async function createExerciseSet(exerciseSet) {
  const response = await fetch(`${API_BASE_URL}/exercise-sets`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(exerciseSet),
  })

  if (!response.ok) {
    throw new Error(
      `Failed to create exercise set: ${response.status} ${response.statusText}`,
    )
  }

  return response.json()
}