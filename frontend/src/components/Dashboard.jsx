import { useState, useEffect } from 'react'
import { getWorkoutLogs } from '../services/api'
import { getBodyWeightLogs } from '../services/api'
import { getNutritionLogs } from '../services/api'

function Dashboard({ refreshKey }) {
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [totalWorkouts, setTotalWorkouts] = useState(0)
  const [latestWeight, setLatestWeight] = useState(null)
  const [latestNutrition, setLatestNutrition] = useState(null)

  useEffect(() => {
    async function loadData() {
      setLoading(true)
      setError(null)
      try {
        const [workoutData, weightData, nutritionData] = await Promise.all([
          getWorkoutLogs(),
          getBodyWeightLogs(),
          getNutritionLogs(),
        ])
        // total workout logs
        setTotalWorkouts(Array.isArray(workoutData) ? workoutData.length : 0)
        // latest weight (newest by date)
        if (Array.isArray(weightData) && weightData.length > 0) {
          const sortedWeight = weightData.slice().sort((a, b) => {
            const dateA = new Date(a.logDate || a.measurementDate || 0)
            const dateB = new Date(b.logDate || b.measurementDate || 0)
            return dateB - dateA
          })
          setLatestWeight(sortedWeight[0])
        }
        // latest nutrition (newest by date)
        if (Array.isArray(nutritionData) && nutritionData.length > 0) {
          const sortedNut = nutritionData.slice().sort((a, b) => {
            const dateA = new Date(a.logDate || a.measurementDate || 0)
            const dateB = new Date(b.logDate || b.measurementDate || 0)
            return dateB - dateA
          })
          setLatestNutrition(sortedNut[0])
        }
      } catch (err) {
        setError(err.message || 'Failed to load dashboard data')
      } finally {
        setLoading(false)
      }
    }
    loadData()
  }, [refreshKey])

  if (loading) {
    return <p className="status-message">Loading dashboard...</p>
  }
  if (error) {
    return <p className="error-message">Error: {error}</p>
  }

  return (
    <section className="dashboard-section">
      <h2 className="dashboard-title">Dashboard Overview</h2>
      <div className="dashboard-grid">
        <div className="dashboard-card">
          <strong>Total Workouts</strong>
          <span>{totalWorkouts}</span>
        </div>
        <div className="dashboard-card">
          <strong>Latest Body Weight</strong>
          {latestWeight ? (
            <span>{latestWeight.weight} kg ({latestWeight.logDate || latestWeight.measurementDate})</span>
          ) : (
            <span>No weight logged</span>
          )}
        </div>
        <div className="dashboard-card">
          <strong>Latest Nutrition</strong>
          {latestNutrition ? (
            <span>{latestNutrition.calories} kcal, {latestNutrition.protein}g protein, {latestNutrition.carbs}g carbs, {latestNutrition.fat}g fat ({latestNutrition.logDate || latestNutrition.measurementDate})</span>
          ) : (
            <span>No nutrition logged</span>
          )}
        </div>
      </div>
      <style>{`
        .dashboard-section { margin-top: 48px; text-align: left; }
        .dashboard-title { font-size: 22px; font-weight: 600; margin: 0 0 16px; color: var(--text-h); }
        .dashboard-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 16px; }
        .dashboard-card { background: var(--bg); border: 1px solid var(--border); border-radius: 8px; padding: 16px; box-shadow: var(--shadow); }
        .dashboard-card strong { display: block; font-size: 14px; color: var(--text); margin-bottom: 8px; }
        .dashboard-card span { font-size: 15px; color: var(--text-h); }
      `}</style>
    </section>
  )
}

export default Dashboard
