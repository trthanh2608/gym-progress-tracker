const API_BASE_URL = '/api'

export const DEFAULT_READ_TIMEOUT_MS = 15_000
export const DEFAULT_MUTATION_TIMEOUT_MS = 20_000

const MAX_RETRY_AFTER_SECONDS = 86_400

const READ_TIMEOUT_MESSAGE = 'The request timed out. Check your connection and try again.'
const MUTATION_TIMEOUT_MESSAGE =
  'The request timed out before the server responded. Your change may still have been saved — refresh to check before trying again.'
const LOGIN_TIMEOUT_MESSAGE =
  'Sign-in timed out before the server responded. Refresh and check your session before trying again.'
const REGISTER_TIMEOUT_MESSAGE =
  'Account creation timed out before the server responded. Your account may still have been created — try signing in or checking before submitting again.'
const LOGOUT_TIMEOUT_MESSAGE =
  'Sign-out timed out before the server responded. Refresh the page to confirm your session state.'
const UNEXPECTED_RESPONSE_MESSAGE = 'The server returned an unexpected response. Please try again.'
const SESSION_CHECK_ERROR_MESSAGE = 'Unable to check your session. Please try again.'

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

function createTimeoutError(message) {
  const error = new Error(message)
  error.name = 'TimeoutError'
  return error
}

function createRateLimitError(message) {
  const error = new Error(message)
  error.name = 'RateLimitError'
  error.status = 429
  return error
}

function resolveTimeoutMs(timeoutMs, fallback) {
  return Number.isFinite(timeoutMs) && timeoutMs > 0 ? timeoutMs : fallback
}

function createRequestScope(outerSignal, timeoutMs, dispatchedTimeoutMessage = READ_TIMEOUT_MESSAGE) {
  const timeoutController = new AbortController()
  const timeoutReason = Symbol('request-timeout')
  let mutationDispatched = false
  const timer = setTimeout(() => timeoutController.abort(timeoutReason), timeoutMs)
  const signal = outerSignal
    ? AbortSignal.any([outerSignal, timeoutController.signal])
    : timeoutController.signal

  return {
    signal,
    markDispatched() {
      mutationDispatched = true
    },
    checkCancelled() {
      if (!signal.aborted) return
      // AbortSignal.any keeps the first abort reason, preserving timeout vs outer cancellation precedence.
      if (signal.reason === timeoutReason) {
        throw createTimeoutError(mutationDispatched ? dispatchedTimeoutMessage : READ_TIMEOUT_MESSAGE)
      }
      signal.throwIfAborted()
    },
    cleanup() {
      clearTimeout(timer)
    },
  }
}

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

async function buildRateLimitMessage(response, prefix, checkCancelled) {
  let seconds = parseRetryAfterHeader(response)
  if (seconds == null) {
    const body = await response.json().catch(() => null)
    checkCancelled?.()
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

async function parseJsonSafely(response, checkCancelled) {
  if (response.status === 204) {
    return null
  }
  try {
    return await response.json()
  } catch {
    checkCancelled?.()
    throw new Error(UNEXPECTED_RESPONSE_MESSAGE)
  } finally {
    checkCancelled?.()
  }
}

function isValidCurrentUser(user) {
  if (user === null || typeof user !== 'object' || Array.isArray(user)) {
    return false
  }
  const id = user.id
  if (!Number.isSafeInteger(id) || id <= 0) {
    return false
  }
  if (typeof user.username !== 'string' || user.username.trim().length === 0) {
    return false
  }
  return user.email === undefined || user.email === null || typeof user.email === 'string'
}

// Cookies stay in the browser's cookie jar. Fetch a fresh CSRF token for every write,
// so login/logout token rotation and session expiry cannot leave a cached token behind.
async function apiFetch(url, options = {}) {
  const { requestScope, ...fetchOptions } = options
  const signal = requestScope?.signal ?? fetchOptions.signal
  const checkCancelled = requestScope?.checkCancelled ?? (() => signal?.throwIfAborted())
  checkCancelled()

  const method = (fetchOptions.method || 'GET').toUpperCase()
  const headers = new Headers(fetchOptions.headers)
  const isMutation = !['GET', 'HEAD', 'OPTIONS'].includes(method)

  if (isMutation) {
    let csrfResponse
    try {
      csrfResponse = await fetch(`${API_BASE_URL}/auth/csrf`, {
        credentials: 'include',
        cache: 'no-store',
        signal,
      })
    } finally {
      checkCancelled()
    }
    if (!csrfResponse.ok) {
      if (csrfResponse.status === 429) {
        throw createRateLimitError(await buildRateLimitMessage(csrfResponse, 'Too many requests', checkCancelled))
      }
      throw new Error('Unable to retrieve the security token. Please try again.')
    }
    let csrf = null
    try {
      csrf = await csrfResponse.json()
    } catch {
      checkCancelled()
    }
    checkCancelled()
    if (!csrf?.headerName || !csrf?.token) {
      throw new Error('Unable to retrieve the security token. Please try again.')
    }
    headers.set(csrf.headerName, csrf.token)
  }

  if (isMutation) {
    requestScope?.markDispatched()
  }
  try {
    return await fetch(url, { ...fetchOptions, headers, signal, credentials: 'include' })
  } finally {
    checkCancelled()
  }
}

async function runPublicRequest({ signal, timeoutMs, fallbackTimeoutMs, timeoutMessage } = {}, runner) {
  const scope = createRequestScope(
    signal,
    resolveTimeoutMs(timeoutMs, fallbackTimeoutMs),
    timeoutMessage,
  )
  try {
    return await runner(scope)
  } finally {
    scope.cleanup()
  }
}

async function runPrivateRequest({ signal: callerSignal, timeoutMs, fallbackTimeoutMs, timeoutMessage } = {}, runner) {
  // Capture the scope once so a fallback or body read cannot move to a newer account.
  const session = trackerSession
  const sessionSignal = session?.controller.signal
  const outerSignal = sessionSignal && callerSignal
    ? AbortSignal.any([sessionSignal, callerSignal])
    : sessionSignal ?? callerSignal
  const scope = createRequestScope(
    outerSignal,
    resolveTimeoutMs(timeoutMs, fallbackTimeoutMs),
    timeoutMessage,
  )

  const request = {
    async fetch(path, options) {
      const response = await apiFetch(API_BASE_URL + path, {
        cache: 'no-store',
        ...options,
        requestScope: scope,
      })

      if (session && response.status === 401) {
        if (trackerSession === session) {
          trackerSession = undefined
          session.controller.abort()
          session.onExpired()
        }
        scope.checkCancelled()
      }
      return response
    },
    async json(response) {
      return parseJsonSafely(response, scope.checkCancelled)
    },
    checkCancelled: scope.checkCancelled,
  }

  try {
    return await runner(request)
  } finally {
    scope.cleanup()
  }
}

// A 401 from /me means there is no session. Other failures must remain visible,
// rather than being mistaken for a signed-out user or triggering automatic retries.
export async function getCurrentUser({ signal, timeoutMs } = {}) {
  return runPublicRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_READ_TIMEOUT_MS, timeoutMessage: READ_TIMEOUT_MESSAGE },
    async (scope) => {
      const response = await apiFetch(`${API_BASE_URL}/auth/me`, {
        requestScope: scope,
        cache: 'no-store',
      })
      if (response.status === 401) return null
      if (response.status === 429) {
        throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', scope.checkCancelled))
      }
      if (!response.ok) throw new Error(SESSION_CHECK_ERROR_MESSAGE)
      const user = await parseJsonSafely(response, scope.checkCancelled)
      if (!isValidCurrentUser(user)) {
        throw new Error(SESSION_CHECK_ERROR_MESSAGE)
      }
      return user
    },
  )
}

async function checkAuthResponse(
  response,
  fallbackMessage,
  rateLimitPrefix = 'Too many requests',
  checkCancelled = null,
) {
  if (response.ok) return
  if (response.status === 429) {
    throw createRateLimitError(await buildRateLimitMessage(response, rateLimitPrefix, checkCancelled))
  }
  if (response.status === 403) {
    throw new Error('Your session could not be verified. Please try again.')
  }
  if (response.status === 409) {
    const body = await response.json().catch(() => null)
    checkCancelled?.()
    // Show only known safe messages; never echo arbitrary response/request values.
    const message = body?.message
    if (['Username is already in use', 'Email is already in use'].includes(message)) {
      throw new Error(message)
    }
    throw new Error('That username or email is already in use. Please try another.')
  }
  if (response.status === 400 || response.status === 422) {
    throw new Error('Please check your details and try again.')
  }
  throw new Error(fallbackMessage)
}

export async function login({ username, password }, { signal, timeoutMs } = {}) {
  return runPublicRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: LOGIN_TIMEOUT_MESSAGE },
    async (scope) => {
      const response = await apiFetch(`${API_BASE_URL}/auth/login`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: username.trim(), password }),
        requestScope: scope,
      })
      if (response.status === 401) throw new Error('Invalid username or password.')
      await checkAuthResponse(
        response,
        'Unable to sign in right now. Please try again.',
        'Too many sign-in attempts',
        scope.checkCancelled,
      )
      // The caller retrieves /me to confirm that the browser retained the session cookie.
    },
  )
}

export async function register({ username, email, password }, { signal, timeoutMs } = {}) {
  return runPublicRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: REGISTER_TIMEOUT_MESSAGE },
    async (scope) => {
      const response = await apiFetch(`${API_BASE_URL}/auth/register`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ username: username.trim(), email: email.trim(), password }),
        requestScope: scope,
      })
      await checkAuthResponse(
        response,
        'Unable to create your account right now. Please try again.',
        'Too many registration attempts',
        scope.checkCancelled,
      )
      // Registration creates an account, not an authenticated session.
    },
  )
}

export async function logout({ signal, timeoutMs } = {}) {
  return runPublicRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: LOGOUT_TIMEOUT_MESSAGE },
    async (scope) => {
      const response = await apiFetch(`${API_BASE_URL}/auth/logout`, {
        method: 'POST',
        requestScope: scope,
      })
      await checkAuthResponse(response, 'Unable to log out. Please try again.', 'Too many requests', scope.checkCancelled)
      // Do not parse the empty 204 response or cache the old session's CSRF token.
    },
  )
}

export async function getExercises({ signal, timeoutMs } = {}) {
  return runPublicRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_READ_TIMEOUT_MS, timeoutMessage: READ_TIMEOUT_MESSAGE },
    async (scope) => {
      const response = await apiFetch(`${API_BASE_URL}/exercises`, {
        requestScope: scope,
        cache: 'no-store',
      })

      if (!response.ok) {
        if (response.status === 429) {
          throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', scope.checkCancelled))
        }
        throw new Error('Unable to load exercises. Please try again.')
      }

      return parseJsonSafely(response, scope.checkCancelled)
    },
  )
}

async function checkWorkoutMutation(response, action, record, checkCancelled) {
  if (response.ok) return
  if (response.status === 429) {
    throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', checkCancelled))
  }
  if (response.status === 504) {
    throw createTimeoutError(MUTATION_TIMEOUT_MESSAGE)
  }
  if (response.status === 400 || response.status === 422) {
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

export async function createWorkoutLog(workoutLog, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch('/workout-logs', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(workoutLog),
      })

      await checkWorkoutMutation(response, 'save', 'workout', request.checkCancelled)
      return request.json(response)
    },
  )
}

export async function deleteWorkoutLog(id, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch(`/workout-logs/${encodeURIComponent(id)}`, {
        method: 'DELETE',
      })

      if (response.status === 409) {
        throw new Error('This workout cannot be deleted because it still contains sets. Refresh and try again.')
      }
      await checkWorkoutMutation(response, 'delete', 'workout', request.checkCancelled)
      // DELETE returns no body (204 No Content)
    },
  )
}

export async function createExerciseSet(exerciseSet, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch('/exercise-sets', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(exerciseSet),
      })

      await checkWorkoutMutation(response, 'add', 'exercise set', request.checkCancelled)
      return request.json(response)
    },
  )
}

export async function getWorkoutHistory({ signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_READ_TIMEOUT_MS, timeoutMessage: READ_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch('/workout-logs/history')

      if (!response.ok) {
        if (response.status === 404) {
          const fallbackResponse = await request.fetch('/exercise-sets')
          if (fallbackResponse.ok) {
            return request.json(fallbackResponse)
          }
          if (fallbackResponse.status === 429) {
            throw createRateLimitError(
              await buildRateLimitMessage(fallbackResponse, 'Too many requests', request.checkCancelled),
            )
          }
        }
        if (response.status === 429) {
          throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', request.checkCancelled))
        }
        throw new Error('Unable to load workout history. Please try again.')
      }

      return request.json(response)
    },
  )
}

export async function getWorkoutLogs({ signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_READ_TIMEOUT_MS, timeoutMessage: READ_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch('/workout-logs')

      if (!response.ok) {
        if (response.status === 429) {
          throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', request.checkCancelled))
        }
        throw new Error('Unable to load workout logs. Please try again.')
      }

      return request.json(response)
    },
  )
}

export async function getBodyWeightLogs({ signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_READ_TIMEOUT_MS, timeoutMessage: READ_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch('/body-weight-logs')

      if (!response.ok) {
        if (response.status === 429) {
          throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', request.checkCancelled))
        }
        throw new Error('Unable to load body weight logs. Please try again.')
      }

      return request.json(response)
    },
  )
}

export async function createBodyWeightLog(bodyWeightLog, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch('/body-weight-logs', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(bodyWeightLog),
      })

      await checkEntryMutation(response, 'save', 'body weight', request.checkCancelled)
      return request.json(response)
    },
  )
}

export async function updateBodyWeightLog(id, { logDate, weight }, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch(`/body-weight-logs/${encodeURIComponent(id)}`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ logDate, weight }),
      })
      await checkEntryMutation(response, 'save', 'body weight', request.checkCancelled)
      return request.json(response)
    },
  )
}

export async function deleteBodyWeightLog(id, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch(`/body-weight-logs/${encodeURIComponent(id)}`, {
        method: 'DELETE',
      })
      await checkEntryMutation(response, 'delete', 'body weight', request.checkCancelled)
    },
  )
}

export async function createNutritionLog(nutritionLog, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch('/nutrition-logs', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(nutritionLog),
      })

      await checkEntryMutation(response, 'save', 'nutrition', request.checkCancelled)
      return request.json(response)
    },
  )
}

export async function getNutritionLogs({ signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_READ_TIMEOUT_MS, timeoutMessage: READ_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch('/nutrition-logs')

      if (!response.ok) {
        if (response.status === 429) {
          throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', request.checkCancelled))
        }
        throw new Error('Unable to load nutrition logs. Please try again.')
      }

      return request.json(response)
    },
  )
}

async function checkEntryMutation(response, action, record, checkCancelled) {
  if (response.ok) return
  if (response.status === 429) {
    throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', checkCancelled))
  }
  if (response.status === 504) {
    throw createTimeoutError(MUTATION_TIMEOUT_MESSAGE)
  }
  if (response.status === 400 || response.status === 422) {
    throw new Error(`Check the ${record} date and values, then try again.`)
  }
  if (response.status === 403) {
    throw new Error('Could not verify this request. Please try again.')
  }
  if (response.status === 404) {
    throw new Error(`This ${record} entry is no longer available.`)
  }
  if (response.status === 409) {
    throw new Error(`This ${record} entry conflicts with an existing record. Refresh and try again.`)
  }
  throw new Error(`Could not ${action} this ${record} entry. Please try again.`)
}

export async function updateNutritionLog(id, { logDate, calories, protein, carbs, fat }, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch(`/nutrition-logs/${encodeURIComponent(id)}`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ logDate, calories, protein, carbs, fat }),
      })
      await checkEntryMutation(response, 'save', 'nutrition', request.checkCancelled)
      return request.json(response)
    },
  )
}

export async function deleteNutritionLog(id, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch(`/nutrition-logs/${encodeURIComponent(id)}`, {
        method: 'DELETE',
      })
      await checkEntryMutation(response, 'delete', 'nutrition', request.checkCancelled)
    },
  )
}

// Fetch progress points for a specific exercise
export async function getExerciseProgress(exerciseId, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_READ_TIMEOUT_MS, timeoutMessage: READ_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch(`/exercises/${encodeURIComponent(exerciseId)}/progress`)

      if (!response.ok) {
        if (response.status === 429) {
          throw createRateLimitError(await buildRateLimitMessage(response, 'Too many requests', request.checkCancelled))
        }
        throw new Error('Unable to load exercise progress. Please try again.')
      }

      return request.json(response)
    },
  )
}

export async function updateExerciseSet(setId, exerciseSet, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch(`/exercise-sets/${encodeURIComponent(setId)}`, {
        method: 'PUT',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(exerciseSet),
      })

      await checkWorkoutMutation(response, 'save', 'exercise set', request.checkCancelled)
      return request.json(response)
    },
  )
}

// Delete a single exercise set (DELETE /api/exercise-sets/{id})
export async function deleteExerciseSet(setId, { signal, timeoutMs } = {}) {
  return runPrivateRequest(
    { signal, timeoutMs, fallbackTimeoutMs: DEFAULT_MUTATION_TIMEOUT_MS, timeoutMessage: MUTATION_TIMEOUT_MESSAGE },
    async (request) => {
      const response = await request.fetch(`/exercise-sets/${encodeURIComponent(setId)}`, {
        method: 'DELETE',
      })

      await checkWorkoutMutation(response, 'delete', 'exercise set', request.checkCancelled)
      // DELETE returns no body (204 No Content)
    },
  )
}
