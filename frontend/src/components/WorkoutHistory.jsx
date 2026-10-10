import { useState, useEffect } from 'react'
import { getWorkoutHistory } from '../services/api'

function WorkoutHistory({ refreshKey }) {
  const [workouts, setWorkouts] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)

  useEffect(() => {
    async function loadWorkoutHistory() {
      setLoading(true)
      setError(null)
      try {
        const data = await getWorkoutHistory()
        const normalized = (data || []).map((item, index) => {
          const exerciseName =
            item.exerciseName ||
            item.exercise?.name ||
            item.workoutLog?.exercise?.name ||
            'Unknown Exercise'

          const workoutDate =
            item.workoutDate ||
            item.workoutLog?.workoutDate ||
            'N/A'

          const weight =
            item.weight !== undefined && item.weight !== null
              ? item.weight
              : item.exerciseSet?.weight ?? 0

          const reps =
            item.reps !== undefined && item.reps !== null
              ? item.reps
              : item.exerciseSet?.reps ?? 0

          return {
            id: item.id || `workout-${index}`,
            exerciseName,
            workoutDate,
            weight,
            reps,
          }
        })
        setWorkouts(normalized)
      } catch (err) {
        setError(err.message || 'Failed to load workout history.')
      } finally {
        setLoading(false)
      }
    }

    loadWorkoutHistory()
  }, [refreshKey])

  return (
    <section className="workout-history-section">
      <h2>Workout History</h2>

      {loading && <p className="status-message">Loading workout history...</p>}

      {error && <p className="error-message">Error: {error}</p>}

      {!loading && !error && (
        workouts.length === 0 ? (
          <p className="status-message">No workouts logged yet.</p>
        ) : (
          <ul className="workout-history-list">
            {workouts.map((workout) => (
              <li key={workout.id} className="workout-history-item">
                <div className="workout-item-header">
                  <span className="workout-item-name">{workout.exerciseName}</span>
                  <span className="workout-item-date">{workout.workoutDate}</span>
                </div>
                <div className="workout-item-stats">
                  <span className="workout-stat-badge">
                    <strong>{workout.weight}</strong> kg
                  </span>
                  <span className="workout-stat-badge">
                    <strong>{workout.reps}</strong> reps
                  </span>
                </div>
              </li>
            ))}
          </ul>
        )
      )}

      <style>{`
        .workout-history-section {
          margin-top: 48px;
          text-align: left;
        }

        .workout-history-section h2 {
          font-size: 22px;
          font-weight: 600;
          margin: 0 0 16px;
          color: var(--text-h);
        }

        .workout-history-list {
          list-style: none;
          padding: 0;
          margin: 0;
          display: grid;
          grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
          gap: 16px;
        }

        .workout-history-item {
          background: var(--bg);
          border: 1px solid var(--border);
          border-radius: 8px;
          padding: 16px;
          display: flex;
          flex-direction: column;
          gap: 12px;
          box-shadow: var(--shadow);
          transition: border-color 0.2s ease, transform 0.2s ease;
        }

        .workout-history-item:hover {
          border-color: var(--accent);
          transform: translateY(-2px);
        }

        .workout-item-header {
          display: flex;
          justify-content: space-between;
          align-items: baseline;
          gap: 8px;
        }

        .workout-item-name {
          font-size: 16px;
          font-weight: 600;
          color: var(--text-h);
        }

        .workout-item-date {
          font-size: 13px;
          color: var(--text);
          white-space: nowrap;
        }

        .workout-item-stats {
          display: flex;
          gap: 10px;
        }

        .workout-stat-badge {
          font-size: 13px;
          color: var(--text-h);
          background-color: var(--accent-bg, rgba(59, 130, 246, 0.1));
          border: 1px solid var(--border);
          border-radius: 6px;
          padding: 4px 10px;
        }

        .workout-stat-badge strong {
          color: var(--accent);
          font-weight: 600;
        }
      `}</style>
    </section>
  )
}

export default WorkoutHistory
