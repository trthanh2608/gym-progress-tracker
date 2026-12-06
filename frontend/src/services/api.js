const API_BASE_URL = '/api'

let trackerSession

// The app opens one request scope after /me confirms the signed-in account.
export function startTrackerSession(onExpired) {
  trackerSession?.controller.abort()
  const session = { controller: new AbortController(), onExpired }
  trackerSession = session
  return () => {
    if (trackerSession === session) trackerSession = undefined
    session.controller.abort()
  }
}

const MAX_RETRY_AFTER_SECONDS = 86_400

function parseRetryAfterHeader(response) {
  const raw = response.headers?.get?.('Retry-After')?.trim()
  if (!raw) return null
  if (/^\d+$/.test(raw)) {
    const seconds = Number(raw)
    if (seconds >= 1) return Math.min(MAX_RETRY_AFTER_SECONDS, seconds)
    return null
  }
  const timestamp = Date.parse(raw)
  if (Number.isFinite(timestamp)) {
    const delta = Math.ceil((timestamp - Date.now()) / 1000)
    if (delta >= 1) return Math.min(MAX_RETRY_AFTER_SECONDS, delta)
  }
  return null
}

async function buildRateLimitMessage(response, prefix) {
  let seconds = parseRetryAfterHeader(response)
  if (seconds == null) {
    const body = await response.json().catch(() => null)
    const candidate = body?.retryAfterSeconds
    if (Number.isInteger(candidate) && candidate >= 1) {
      seconds = Math.min(MAX_RETRY_AFTER_SECONDS, candidate)
    }
  }
  if (seconds == null) {
    return `${prefix}. Please wait a moment and try again.`
  }
  if (seconds === 1) {
    return `${prefix}. Please wait 1 second and try again.`
  }
  if (seconds < 60) {
    return `${prefix}. Please wait ${seconds} seconds and try again.`
  }
  const minutes = Math.ceil(seconds / 60)
  return `${prefix}. Please wait about ${minutes} ${minutes === 1 ? 'minute' : 'minutes'} and try again.`
}

// Cookies stay in the browser's cookie jar. Fetch a fresh CSRF token for every write,
// so login/logout token rotation and session expiry cannot leave a cached token behind.
async function apiFetch(url, options = {}) {
  const { signal } = options
  signal?.throwIfAborted()
  const method = (options.method || 'GET').toUpperCase()
  const headers = new Headers(options.headers)
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method)) {
    const csrfResponse = await fetch(`${API_BASE_URL}/auth/csrf`, {
      credentials: 'include',
      cache: 'no-store',
      signal,
    })
    if (!csrfResponse.ok) {
      if (csrfResponse.status === 429) {
        throw new Error(await buildRateLimitMessage(csrfResponse, 'Too many requests'))
      }
      throw new Error('Unable to retrieve the security token. Please try again.')
    }
    const csrf = await csrfResponse.json().catch(() => null)
    signal?.throwIfAborted()
    if (!csrf?.headerName || !csrf?.token) {
      throw new Error('Unable to retrieve the security token. Please try again.')
    }
    headers.set(csrf.headerName, csrf.token)
  }
  return fetch(url, { ...options, headers, credentials: 'include' })
}

function privateRequest(callerSignal) {
  // Capture the scope once so a fallback or body read cannot move to a newer account.
  const session = trackerSession
  const sessionSignal = session?.controller.signal
  const signal = sessionSignal && callerSignal
    ? AbortSignal.any([sessionSignal, callerSignal])
    : sessionSignal ?? callerSignal

  return {
    async fetch(path, options) {
      let response
      try {
        response = await apiFetch(API_BASE_URL + path, { cache: 'no-store', ...options, signal })
      } finally {
        signal?.throwIfAborted()
      }

      if (session && trackerSession === session && response.status === 401) {
        trackerSession = undefined
        session.controller.abort()
        session.onExpired()
        signal.throwIfAborted()
      }
      return response
    },
    async json(response) {
      try {
        return await response.json()
      } finally {
        signal?.throwIfAborted()
      }
    },
  }
}

// A 401 from /me means there is no session. Other failures must remain visible,
// rather than being mistaken for a signed-out user or triggering automatic retries.
export async function getCurrentUser({ signal } = {}) {
  const response = await apiFetch(`${API_BASE_URL}/auth/me`, { signal, cache: 'no-store' })
  if (response.status === 401) return null
  if (!response.ok) throw new Error('Unable to check your session. Please try again.')
  return response.json()
}

async function checkAuthResponse(response, fallbackMessage, rateLimitPrefix = 'Too many requests') {
  if (response.ok) return
  if (response.status === 429) {
    throw new Error(await buildRateLimitMessage(response, rateLimitPrefix))
  }
  if (response.status === 403) {
    throw new Error('Your session could not be verified. Please try again.')
  }
  if (response.status === 409) {
    const body = await response.json().catch(() => null)
    // Show only known safe messages; never echo arbitrary response/request values.
    const message = body?.message
    if (['Username is already in use', 'Email is already in use'].includes(message)) {
      throw new Error(message)
    }
    throw new Error('That username or email is already in use. Please try another.')
  }
  if (response.status === 400) {
    throw new Error('Please check your details and try again.')
  }
  throw new Error(fallbackMessage)
}

export async function login({ username, password }) {
  const response = await apiFetch(`${API_BASE_URL}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: username.trim(), password }),
  })
  if (response.status === 401) throw new Error('Invalid username or password.')
  await checkAuthResponse(
    response,
    'Unable to sign in right now. Please try again.',
    'Too many sign-in attempts',
  )
  // The caller retrieves /me to confirm that the browser retained the session cookie.
}

export async function register({ username, email, password }) {
  const response = await apiFetch(`${API_BASE_URL}/auth/register`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: username.trim(), email: email.trim(), password }),
  })
  await checkAuthResponse(
    response,
    'Unable to create your account right now. Please try again.',
    'Too many registration attempts',
  )
  // Registration creates an account, not an authenticated session.
}

export async function logout() {
  const response = await apiFetch(`${API_BASE_URL}/auth/logout`, { method: 'POST' })
  await checkAuthResponse(response, 'Unable to log out. Please try again.')
  // Do not parse the empty 204 response or cache the old session's CSRF token.
}

export async function getExercises({ signal } = {}) {
  const response = await apiFetch(`${API_BASE_URL}/exercises`, { signal, cache: 'no-store' })

  if (!response.ok) {
    throw new Error(
      `Failed to fetch exercises: ${response.status} ${response.statusText}`,
    )
  }

  return response.json()
}

async function checkWorkoutMutation(response, action, record) {
  if (response.ok) return
  if (response.status === 429) {
    throw new Error(await buildRateLimitMessage(response, 'Too many requests'))
  }
  if (response.status === 400) {
    throw new Error(`Please check the ${record} values (weight >= 0, whole-number reps >= 1) and try again.`)
  }
  if (response.status === 403) {
    throw new Error('Could not verify this request. Please try again.')
  }
  if (response.status === 404) {
    throw new Error(`This ${record} is no longer available.`)
  }
  if (response.status === 409) {
    throw new Error(`This ${record} conflicts with an existing record. Refresh and try again.`)
  }
  throw new Error(`Could not ${action} this ${record}. Please try again.`)
}

export async function createWorkoutLog(workoutLog, { signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch('/workout-logs', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(workoutLog),
  })

  await checkWorkoutMutation(response, 'save', 'workout')
  return request.json(response)
}

export async function deleteWorkoutLog(id, { signal } = {}) {
  const response = await privateRequest(signal).fetch(`/workout-logs/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })

  if (response.status === 409) {
    throw new Error('This workout cannot be deleted because it still contains sets. Refresh and try again.')
  }
  await checkWorkoutMutation(response, 'delete', 'workout')
  // DELETE returns no body (204 No Content)
}

export async function createExerciseSet(exerciseSet, { signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch('/exercise-sets', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(exerciseSet),
  })

  await checkWorkoutMutation(response, 'add', 'exercise set')
  return request.json(response)
}

export async function getWorkoutHistory({ signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch('/workout-logs/history')

  if (!response.ok) {
    if (response.status === 404) {
      const fallbackResponse = await request.fetch('/exercise-sets')
      if (fallbackResponse.ok) {
        return request.json(fallbackResponse)
      }
    }
    throw new Error(
      `Failed to fetch workout history: ${response.status} ${response.statusText}`,
    )
  }

  return request.json(response)
}

export async function getWorkoutLogs({ signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch('/workout-logs')

  if (!response.ok) {
    throw new Error(`Failed to fetch workout logs: ${response.status} ${response.statusText}`)
  }

  return request.json(response)
}

export async function getBodyWeightLogs({ signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch('/body-weight-logs')

  if (!response.ok) {
    throw new Error(
      `Failed to fetch body weight logs: ${response.status} ${response.statusText}`,
    )
  }

  return request.json(response)
}

export async function createBodyWeightLog(bodyWeightLog) {
  const request = privateRequest()
  const response = await request.fetch('/body-weight-logs', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(bodyWeightLog),
  })

  if (!response.ok) {
    let errorMessage = `Failed to save body weight: ${response.status} ${response.statusText}`
    try {
      const errorData = await request.json(response)
      if (errorData && (errorData.message || errorData.error)) {
        errorMessage = errorData.message || errorData.error
      }
    } catch (err) {
      if (err.name === 'AbortError') throw err
      // ignore json parse error
    }
    throw new Error(errorMessage)
  }

  return request.json(response)
}

export async function updateBodyWeightLog(id, { logDate, weight }, { signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch(`/body-weight-logs/${encodeURIComponent(id)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ logDate, weight }),
  })
  checkEntryMutation(response, 'save', 'body weight')
  return request.json(response)
}

export async function deleteBodyWeightLog(id, { signal } = {}) {
  const response = await privateRequest(signal).fetch(`/body-weight-logs/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
  checkEntryMutation(response, 'delete', 'body weight')
}

export async function createNutritionLog(nutritionLog) {
  const request = privateRequest()
  const response = await request.fetch('/nutrition-logs', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(nutritionLog),
  })

  if (!response.ok) {
    throw new Error(`Failed to create nutrition log: ${response.status} ${response.statusText}`)
  }

  return request.json(response)
}

export async function getNutritionLogs({ signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch('/nutrition-logs')

  if (!response.ok) {
    throw new Error(`Failed to fetch nutrition logs: ${response.status} ${response.statusText}`)
  }

  return request.json(response)
}

function checkEntryMutation(response, action, record) {
  if (response.ok) return
  if (response.status === 400) {
    throw new Error(`Check the ${record} date and values, then try again.`)
  }
  if (response.status === 403) {
    throw new Error('Could not verify this request. Please try again.')
  }
  if (response.status === 404) {
    throw new Error(`This ${record} entry is no longer available.`)
  }
  throw new Error(`Could not ${action} this ${record} entry. Please try again.`)
}

export async function updateNutritionLog(id, { logDate, calories, protein, carbs, fat }, { signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch(`/nutrition-logs/${encodeURIComponent(id)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ logDate, calories, protein, carbs, fat }),
  })
  checkEntryMutation(response, 'save', 'nutrition')
  return request.json(response)
}

export async function deleteNutritionLog(id, { signal } = {}) {
  const response = await privateRequest(signal).fetch(`/nutrition-logs/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
  checkEntryMutation(response, 'delete', 'nutrition')
}

// Fetch progress points for a specific exercise
export async function getExerciseProgress(exerciseId, { signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch(`/exercises/${encodeURIComponent(exerciseId)}/progress`)

  if (!response.ok) {
    throw new Error(`Failed to fetch exercise progress: ${response.status} ${response.statusText}`)
  }

  return request.json(response)
}
export async function updateExerciseSet(setId, exerciseSet, { signal } = {}) {
  const request = privateRequest(signal)
  const response = await request.fetch(`/exercise-sets/${encodeURIComponent(setId)}`, {
    method: 'PUT',
    headers: {
      'Content-Type': 'application/json',
    },
    body: JSON.stringify(exerciseSet),
  })

  await checkWorkoutMutation(response, 'save', 'exercise set')
  return request.json(response)
}

// Delete a single exercise set (DELETE /api/exercise-sets/{id})
export async function deleteExerciseSet(setId, { signal } = {}) {
  const response = await privateRequest(signal).fetch(`/exercise-sets/${encodeURIComponent(setId)}`, {
    method: 'DELETE',
  })

  await checkWorkoutMutation(response, 'delete', 'exercise set')
  // DELETE returns no body (204 No Content)
}
