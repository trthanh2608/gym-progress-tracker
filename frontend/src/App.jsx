import { useState, useEffect } from 'react'
import Header from './components/Header'
import DashboardCard from './components/DashboardCard'
import WorkoutForm from './components/WorkoutForm'
import WorkoutHistory from './components/WorkoutHistory'
import BodyWeightForm from './components/BodyWeightForm'
import BodyWeightHistory from './components/BodyWeightHistory'
import NutritionForm from './components/NutritionForm'
import NutritionHistory from './components/NutritionHistory'
import Dashboard from './components/Dashboard'
import { getExercises } from './services/api'
import './App.css'

function App() {
  const [exercises, setExercises] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [workoutRefreshKey, setWorkoutRefreshKey] = useState(0)
  const [weightRefreshKey, setWeightRefreshKey] = useState(0)
  const [nutritionRefreshKey, setNutritionRefreshKey] = useState(0)
  const [dashboardRefreshKey, setDashboardRefreshKey] = useState(0)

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

  const handleWorkoutAdded = () => {
    setWorkoutRefreshKey((prev) => prev + 1)
    setDashboardRefreshKey((prev) => prev + 1)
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
      <Header />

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

      <WorkoutHistory refreshKey={workoutRefreshKey} />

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
                </li>
              ))}
            </ul>
          )
        )}
      </section>
    </div>
  )
}

export default App
