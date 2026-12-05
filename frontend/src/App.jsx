import { useState, useEffect, useRef } from 'react'
import Header from './components/Header'
import DashboardCard from './components/DashboardCard'
import WorkoutForm from './components/WorkoutForm'
import WorkoutHistory from './components/WorkoutHistory'
import BodyWeightForm from './components/BodyWeightForm'
import BodyWeightHistory from './components/BodyWeightHistory'
import NutritionForm from './components/NutritionForm'
import NutritionHistory from './components/NutritionHistory'
import Dashboard from './components/Dashboard'
import Login from './components/Login'
import Register from './components/Register'
import { getCurrentUser, getExercises, logout } from './services/api'
import './App.css';
import ExerciseProgressChart from './components/ExerciseProgressChart';

// Keeping tracker state inside this component means logout unmounts all loaded data.
function Tracker({ user, onLogout, loggingOut, logoutError }) {
  const [exercises, setExercises] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [workoutRefreshKey, setWorkoutRefreshKey] = useState(0)
  const [weightRefreshKey, setWeightRefreshKey] = useState(0)
  const [nutritionRefreshKey, setNutritionRefreshKey] = useState(0)
  const [dashboardRefreshKey, setDashboardRefreshKey] = useState(0);
  const [selectedExercise, setSelectedExercise] = useState(null)
  const [progressVersions, setProgressVersions] = useState({})

  useEffect(() => {
    async function loadExercises() {
      try {
        const data = await getExercises()
        setExercises(data)
      } catch (err) {
        setError(err.message)
      } finally {
        setLoading(false)
      }
    }

    loadExercises()
  }, [])

  const refreshProgress = (exerciseId) => {
    const key = exerciseId ?? 'all'
    setProgressVersions(previous => ({ ...previous, [key]: (previous[key] ?? 0) + 1 }))
  }

  const handleWorkoutAdded = (exerciseId) => {
    setWorkoutRefreshKey((prev) => prev + 1)
    setDashboardRefreshKey((prev) => prev + 1)
    refreshProgress(exerciseId)
  }

  const handleWeightAdded = () => {
    setWeightRefreshKey((prev) => prev + 1)
    setDashboardRefreshKey((prev) => prev + 1)
  }

  const handleNutritionAdded = () => {
    setNutritionRefreshKey((prev) => prev + 1)
    setDashboardRefreshKey((prev) => prev + 1)
  }

  return (
    <div className="app-container">
      <Header user={user} onLogout={onLogout} loggingOut={loggingOut} logoutError={logoutError} />

<Dashboard refreshKey={dashboardRefreshKey} />

      <main className="cards-grid">
        <DashboardCard
          title="Workout"
          description="Log and review your training sessions, exercises, sets, and reps."
        />
        <DashboardCard
          title="Nutrition"
          description="Monitor your daily meals, calories, and macronutrient targets."
        />
        <DashboardCard
          title="Body Weight"
          description="Record your weight entries and follow your long-term progress."
        />
      </main>

      <WorkoutForm onWorkoutAdded={handleWorkoutAdded} />

      <WorkoutHistory refreshKey={workoutRefreshKey} onSetChanged={refreshProgress} />

      <BodyWeightForm onWeightAdded={handleWeightAdded} />

      <BodyWeightHistory refreshKey={weightRefreshKey} />

      <NutritionForm onNutritionAdded={handleNutritionAdded} />

      <NutritionHistory refreshKey={nutritionRefreshKey} />

      <section className="exercises-section">
        <h2>Available Exercises</h2>

        {loading && <p className="status-message">Loading exercises...</p>}

        {error && <p className="error-message">Error: {error}</p>}

        {!loading && !error && (
          exercises.length === 0 ? (
            <p className="status-message">No exercises found.</p>
          ) : (
            <ul className="exercise-list">
              {exercises.map((exercise) => (
                <li key={exercise.id} className="exercise-item">
                  <span className="exercise-name">{exercise.name}</span>
                  <span className="exercise-muscle">{exercise.muscleGroup}</span>
                  <button className="progress-button" onClick={() => setSelectedExercise(exercise)}>Progress</button>
                </li>
              ))}
            </ul>
          )
        )}
      </section>
      {selectedExercise && (
        <ExerciseProgressChart
          exercise={selectedExercise}
          refreshKey={(progressVersions[selectedExercise.id] ?? 0) + (progressVersions.all ?? 0)}
          onClose={() => setSelectedExercise(null)}
        />
      )}
    </div>
  )
}

function App() {
  const [session, setSession] = useState({ status: 'checking', user: null, error: '' })
  const [sessionCheck, setSessionCheck] = useState(0)
  const [authView, setAuthView] = useState('login')
  const [notice, setNotice] = useState('')
  const [loggingOut, setLoggingOut] = useState(false)
  const [logoutError, setLogoutError] = useState('')
  const logoutInFlight = useRef(false)

  useEffect(() => {
    const controller = new AbortController()
    let active = true

    async function restoreSession() {
      try {
        const user = await getCurrentUser({ signal: controller.signal })
        if (active) setSession({ status: user ? 'authenticated' : 'guest', user, error: '' })
      } catch (err) {
        if (active && err.name !== 'AbortError') {
          setSession({ status: 'error', user: null,
            error: 'Unable to check your session. Make sure the backend is running, then try again.' })
        }
      }
    }

    restoreSession()
    return () => {
      active = false
      controller.abort()
    }
  }, [sessionCheck])

  function handleAuthenticated(user) {
    setNotice('')
    setLogoutError('')
    setSession({ status: 'authenticated', user, error: '' })
  }

  async function handleLogout() {
    if (logoutInFlight.current) return
    logoutInFlight.current = true
    setLoggingOut(true)
    setLogoutError('')
    try {
      await logout()
      setAuthView('login')
      setNotice('You have been logged out.')
      setSession({ status: 'guest', user: null, error: '' })
    } catch (err) {
      setLogoutError(err instanceof TypeError
        ? 'Cannot reach the server. Please try logging out again.'
        : err.message || 'Unable to log out. Please try again.')
    } finally {
      logoutInFlight.current = false
      setLoggingOut(false)
    }
  }

  if (session.status === 'authenticated') {
    return <Tracker key={session.user.id} user={session.user} onLogout={handleLogout}
      loggingOut={loggingOut} logoutError={logoutError} />
  }

  return (
    <div className="app-container auth-shell">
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
      ) : authView === 'register' ? (
        <Register onShowLogin={() => setAuthView('login')} onRegistered={() => {
          setNotice('Account created successfully. Sign in to continue.')
          setAuthView('login')
        }} />
      ) : (
        <Login onAuthenticated={handleAuthenticated} successMessage={notice}
          onShowRegister={() => { setNotice(''); setAuthView('register') }} />
      )}
    </div>
  )
}

export default App
