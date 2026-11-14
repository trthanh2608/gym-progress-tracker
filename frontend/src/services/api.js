const API_BASE_URL = 'http://localhost:8080/api'

// Cookies stay in the browser's cookie jar. Fetch a fresh CSRF token for every write,
// so login/logout token rotation and session expiry cannot leave a cached token behind.
async function apiFetch(url, options = {}) {
  const method = (options.method || 'GET').toUpperCase()
  const headers = new Headers(options.headers)
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    const csrfResponse = await fetch(`${API_BASE_URL}/auth/csrf`, {
      credentials: 'include',
      cache: 'no-store',
    })
    if (!csrfResponse.ok) {
      throw new Error('Unable to retrieve the security token. Please try again.')
    }
    const csrf = await csrfResponse.json()
    headers.set(csrf.headerName, csrf.token)
  }
  return fetch(url, { ...options, headers, credentials: 'include' })
}

export async function getExercises() {
  const response = await apiFetch(`${API_BASE_URL}/exercises`)

  if (!response.ok) {
    throw new Error(
      `Failed to fetch exercises: ${response.status} ${response.statusText}`,
    )
  }

  return response.json()
}

export async function createWorkoutLog(workoutLog) {
  const response = await apiFetch(`${API_BASE_URL}/workout-logs`, {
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
  const response = await apiFetch(`${API_BASE_URL}/exercise-sets`, {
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

export async function getWorkoutHistory() {
  const response = await apiFetch(`${API_BASE_URL}/workout-logs/history`)

  if (!response.ok) {
    if (response.status === 404) {
      const fallbackResponse = await apiFetch(`${API_BASE_URL}/exercise-sets`)
      if (fallbackResponse.ok) {
        return fallbackResponse.json()
      }
    }
    throw new Error(
      `Failed to fetch workout history: ${response.status} ${response.statusText}`,
    )
  }

  return response.json()
}

export const getWorkoutLogs = getWorkoutHistory

export async function getBodyWeightLogs() {
  const response = await apiFetch(`${API_BASE_URL}/body-weight-logs`)

  if (!response.ok) {
    throw new Error(
      `Failed to fetch body weight logs: ${response.status} ${response.statusText}`,
    )
  }

  return response.json()
}

export async function createBodyWeightLog(bodyWeightLog) {
  const response = await apiFetch(`${API_BASE_URL}/body-weight-logs`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(bodyWeightLog),
  })

  if (!response.ok) {
    let errorMessage = `Failed to save body weight: ${response.status} ${response.statusText}`
    try {
      const errorData = await response.json()
      if (errorData && (errorData.message || errorData.error)) {
        errorMessage = errorData.message || errorData.error
      }
    } catch {
      // ignore json parse error
    }
    throw new Error(errorMessage)
  }

  return response.json()
}
export async function createNutritionLog(nutritionLog) {
  const response = await apiFetch(`${API_BASE_URL}/nutrition-logs`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(nutritionLog),
  })

  if (!response.ok) {
    throw new Error(`Failed to create nutrition log: ${response.status} ${response.statusText}`)
  }

  return response.json()
}

export async function getNutritionLogs() {
  const response = await apiFetch(`${API_BASE_URL}/nutrition-logs`)

  if (!response.ok) {
    throw new Error(`Failed to fetch nutrition logs: ${response.status} ${response.statusText}`)
  }

  return response.json()
}

// Fetch progress points for a specific exercise
export async function getExerciseProgress(exerciseId) {
  const response = await apiFetch(`${API_BASE_URL}/exercises/${exerciseId}/progress`)

  if (!response.ok) {
    throw new Error(`Failed to fetch exercise progress: ${response.status} ${response.statusText}`)
  }

  return response.json()
}
export async function updateExerciseSet(setId, exerciseSet) {
  const response = await apiFetch(`${API_BASE_URL}/exercise-sets/${setId}`, {
    method: 'PUT',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(exerciseSet),
  })

  if (!response.ok) {
    throw new Error(`Failed to update exercise set: ${response.status} ${response.statusText}`)
  }
  return response.json()
}

// Delete a single exercise set (DELETE /api/exercise-sets/{id})
export async function deleteExerciseSet(setId) {
  const response = await apiFetch(`${API_BASE_URL}/exercise-sets/${setId}`, {
    method: 'DELETE',
  })

  if (!response.ok) {
    throw new Error(`Failed to delete exercise set: ${response.status} ${response.statusText}`)
  }
  // DELETE returns no body (204 No Content)

}
