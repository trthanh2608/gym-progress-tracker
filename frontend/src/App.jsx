import { useState, useEffect, useRef, useCallback } from 'react'
import AppShell from './components/AppShell'
import Header from './components/Header'
import ThemeToggle from './components/ThemeToggle'
import WorkoutForm from './components/WorkoutForm'
import WorkoutHistory from './components/WorkoutHistory'
import BodyWeightForm from './components/BodyWeightForm'
import BodyWeightHistory from './components/BodyWeightHistory'
import BodyWeightSummary from './components/BodyWeightSummary'
import NutritionForm from './components/NutritionForm'
import NutritionHistory from './components/NutritionHistory'
import DailyNutritionSummary from './components/DailyNutritionSummary'
import Dashboard from './components/Dashboard'
import Login from './components/Login'
import Register from './components/Register'
import {
  getBodyWeightLogs,
  getCurrentUser,
  getExercises,
  getNutritionLogs,
  getWorkoutHistory,
  getWorkoutLogs,
  logout,
  startTrackerSession,
} from './services/api'
import useTrackerCollection from './hooks/useTrackerCollection'
import { sortLogsByDate } from './utils/logMeasurements'
import { parseSectionFromHash, sectionHash } from './utils/navigation'
import { getExerciseImage } from './utils/exerciseMedia'
import { applyTheme, cycleTheme, readStoredTheme } from './utils/theme'
import { normalizeWorkoutHistory } from './utils/workoutHistory'
import './App.css'
import ExerciseProgressChart from './components/ExerciseProgressChart'

// Keeping tracker state inside this component means logout unmounts all loaded data.
function Tracker({ user, onLogout, loggingOut, logoutError, theme, onToggleTheme }) {
  const [activeSection, setActiveSection] = useState(() => parseSectionFromHash(window.location.hash))
  const [selectedExercise, setSelectedExercise] = useState(null)
  const exercisesCollection = useTrackerCollection(getExercises)
  const workouts = useTrackerCollection(getWorkoutLogs)
  const workoutHistory = useTrackerCollection(getWorkoutHistory, normalizeWorkoutHistory)
  const bodyWeights = useTrackerCollection(getBodyWeightLogs, sortLogsByDate)
  const nutrition = useTrackerCollection(getNutritionLogs, sortLogsByDate)

  useEffect(() => {
    const syncSection = () => {
      setActiveSection(parseSectionFromHash(window.location.hash))
    }

    window.addEventListener('hashchange', syncSection)
    window.addEventListener('popstate', syncSection)
    return () => {
      window.removeEventListener('hashchange', syncSection)
      window.removeEventListener('popstate', syncSection)
    }
  }, [])

  const handleSelectSection = useCallback((sectionId) => {
    const nextSection = parseSectionFromHash(sectionHash(sectionId))
    const nextHash = sectionHash(nextSection)
    if (window.location.hash !== nextHash) {
      window.location.hash = nextHash
    }
    setActiveSection(nextSection)
  }, [])

  const handleWorkoutAdded = () => {
    workoutHistory.refresh()
    workouts.refresh()
  }

  const handleWorkoutDeleted = () => {
    workouts.refresh()
  }

  const renderSection = () => {
    if (activeSection === 'workouts') {
      return (
        <div className="tracker-section-stack">
          <WorkoutForm
            onWorkoutAdded={handleWorkoutAdded}
            exercises={exercisesCollection.records}
            loading={exercisesCollection.loading}
            error={exercisesCollection.error}
            onRetry={exercisesCollection.refresh}
          />
          <WorkoutHistory
            collection={workoutHistory}
            onWorkoutDeleted={handleWorkoutDeleted}
          />
        </div>
      )
    }

    if (activeSection === 'nutrition') {
      return (
        <div className="tracker-section-stack">
          <NutritionForm onNutritionAdded={nutrition.refresh} />
          <DailyNutritionSummary
            nutrition={nutrition}
            headingLevel={2}
            showCollectionState={false}
          />
          <NutritionHistory collection={nutrition} />
        </div>
      )
    }

    if (activeSection === 'body-weight') {
      return (
        <div className="tracker-section-stack">
          <BodyWeightForm
            onWeightAdded={bodyWeights.refresh}
            existingRecords={bodyWeights.records}
          />
          <BodyWeightSummary bodyWeights={bodyWeights} />
          <BodyWeightHistory collection={bodyWeights} />
        </div>
      )
    }

    if (activeSection === 'progress') {
      return (
        <div className="tracker-section-stack">
          <section className="exercises-section">
            <h2>Available Exercises</h2>

            {exercisesCollection.loading && <p className="status-message">Loading exercises...</p>}

            {exercisesCollection.error && (
              <div className="collection-error-row">
                <p className="error-message" role="alert">Error: {exercisesCollection.error}</p>
                <button
                  type="button"
                  className="retry-button"
                  onClick={exercisesCollection.refresh}
                  disabled={exercisesCollection.loading}
                >
                  Retry
                </button>
              </div>
            )}

            {!exercisesCollection.loading && !exercisesCollection.error && (
              exercisesCollection.records.length === 0 ? (
                <p className="status-message">No exercises found.</p>
              ) : (
                <ul className="exercise-list">
                  {exercisesCollection.records.map((exercise) => {
                    const imageSrc = getExerciseImage(exercise.name)
                    return (
                      <li key={exercise.id} className="exercise-item">
                        {imageSrc ? (
                          <div className="exercise-card-media">
                            <img
                              src={imageSrc}
                              alt=""
                              className="exercise-illustration"
                              loading="lazy"
                            />
                          </div>
                        ) : null}
                        <div className="exercise-card-body">
                          <span className="exercise-name">{exercise.name}</span>
                          <span className="exercise-muscle">{exercise.muscleGroup}</span>
                          <button
                            type="button"
                            className="progress-button"
                            onClick={() => setSelectedExercise(exercise)}
                          >
                            Progress
                          </button>
                        </div>
                      </li>
                    )
                  })}
                </ul>
              )
            )}
          </section>

          {selectedExercise && (
            <ExerciseProgressChart
              exercise={selectedExercise}
              onClose={() => setSelectedExercise(null)}
            />
          )}
        </div>
      )
    }

    return (
      <Dashboard
        workouts={workouts}
        workoutHistory={workoutHistory}
        bodyWeights={bodyWeights}
        nutrition={nutrition}
      />
    )
  }

  return (
    <AppShell
      user={user}
      activeSection={activeSection}
      onSelectSection={handleSelectSection}
      onLogout={onLogout}
      loggingOut={loggingOut}
      logoutError={logoutError}
      theme={theme}
      onToggleTheme={onToggleTheme}
    >
      {renderSection()}
    </AppShell>
  )
}

function App() {
  const [session, setSession] = useState({ status: 'checking', user: null, error: '' })
  const [sessionCheck, setSessionCheck] = useState(0)
  const [authView, setAuthView] = useState('login')
  const [notice, setNotice] = useState(null)
  const [loggingOut, setLoggingOut] = useState(false)
  const [logoutError, setLogoutError] = useState('')
  const [theme, setTheme] = useState(() => readStoredTheme())
  const logoutInFlight = useRef(false)
  const stopTrackerSession = useRef(null)

  useEffect(() => {
    applyTheme(theme)
  }, [theme])

  const handleToggleTheme = useCallback(() => {
    setTheme((current) => cycleTheme(current))
  }, [])

  const showGuest = useCallback((nextNotice = null) => {
    stopTrackerSession.current?.()
    stopTrackerSession.current = null
    setAuthView('login')
    setNotice(nextNotice)
    setLogoutError('')
    setSession({ status: 'guest', user: null, error: '' })
  }, [])

  const handleAuthenticated = useCallback((user) => {
    stopTrackerSession.current = startTrackerSession(() => {
      showGuest({ message: 'Your session has expired. Please sign in again.', expired: true })
    })
    setNotice(null)
    setLogoutError('')
    setSession({ status: 'authenticated', user, error: '' })
  }, [showGuest])

  useEffect(() => () => {
    stopTrackerSession.current?.()
    stopTrackerSession.current = null
  }, [])

  useEffect(() => {
    const controller = new AbortController()

    async function restoreSession() {
      try {
        const user = await getCurrentUser({ signal: controller.signal })
        if (controller.signal.aborted) return
        if (user) handleAuthenticated(user)
        else showGuest()
      } catch (err) {
        if (!controller.signal.aborted && err.name !== 'AbortError') {
          setSession({
            status: 'error',
            user: null,
            error: err.name === 'TimeoutError' || err.name === 'RateLimitError'
              ? err.message
              : 'Unable to check your session. Make sure the backend is running, then try again.',
          })
        }
      }
    }

    restoreSession()
    return () => controller.abort()
  }, [sessionCheck, handleAuthenticated, showGuest])

  async function handleLogout() {
    if (logoutInFlight.current) return
    const endingSession = stopTrackerSession.current
    logoutInFlight.current = true
    setLoggingOut(true)
    setLogoutError('')
    try {
      await logout()
      if (stopTrackerSession.current === endingSession) {
        if (window.location.hash) {
          window.history.replaceState(null, '', window.location.pathname + window.location.search)
        }
        showGuest({ message: 'You have been logged out.' })
      }
    } catch (err) {
      if (stopTrackerSession.current === endingSession) {
        setLogoutError(err instanceof TypeError
          ? 'Cannot reach the server. Please try logging out again.'
          : err.message || 'Unable to log out. Please try again.')
      }
    } finally {
      logoutInFlight.current = false
      setLoggingOut(false)
    }
  }

  if (session.status === 'authenticated') {
    return <Tracker key={session.user.id} user={session.user} onLogout={handleLogout}
      loggingOut={loggingOut} logoutError={logoutError} theme={theme} onToggleTheme={handleToggleTheme} />
  }

  return (
    <div className="app-container auth-shell">
      <div className="auth-topbar">
        <ThemeToggle mode={theme} onToggle={handleToggleTheme} />
      </div>
      <Header />
      {session.status === 'checking' ? (
        <main className="auth-card" aria-busy="true">
          <p className="status-message" role="status">Checking your session…</p>
        </main>
      ) : session.status === 'error' ? (
        <main className="auth-card">
          <h2>Connection unavailable</h2>
          <p className="error-message" role="alert">{session.error}</p>
          <button type="button" className="auth-primary" onClick={() => {
            setSession({ status: 'checking', user: null, error: '' })
            setSessionCheck((previous) => previous + 1)
          }}>Try again</button>
        </main>
      ) : loggingOut ? (
        <main className="auth-card" aria-busy="true">
          <p className="status-message" role="status">Finishing sign-out…</p>
        </main>
      ) : authView === 'register' ? (
        <Register onShowLogin={() => setAuthView('login')} onRegistered={() => {
          setNotice({ message: 'Account created successfully. Sign in to continue.' })
          setAuthView('login')
        }} />
      ) : (
        <Login onAuthenticated={handleAuthenticated} notice={notice}
          onShowRegister={() => { setNotice(null); setAuthView('register') }} />
      )}
    </div>
  )
}

export default App
