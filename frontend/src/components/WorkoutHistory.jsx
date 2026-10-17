import { useState, useEffect } from 'react'
import { getWorkoutHistory, updateExerciseSet, deleteExerciseSet } from '../services/api'

function WorkoutHistory({ refreshKey }) {
  const [workouts, setWorkouts] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [localRefreshKey, setLocalRefreshKey] = useState(0)

  // UI state for editing a set
  const [editingId, setEditingId] = useState(null)
  const [editWeight, setEditWeight] = useState('')
  const [editReps, setEditReps] = useState('')
  const [actionLoading, setActionLoading] = useState(false)

  useEffect(() => {
    let ignore = false

    async function loadHistory() {
      try {
        const data = await getWorkoutHistory()
        if (ignore) return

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

          // Extract exerciseSetId for edit/delete
          const exerciseSetId =
            item.exerciseSetId ??
            item.exerciseSet?.id ??
            (item.id != null && item.workoutLog != null ? item.id : null)

          const setNumber =
            item.setNumber ??
            item.exerciseSet?.setNumber ??
            1

          const workoutLog =
            item.workoutLog ??
            (item.workoutLogId ? { id: item.workoutLogId } : null)

          return {
            id: item.id || `workout-${index}`,
            exerciseName,
            workoutDate,
            weight,
            reps,
            exerciseSetId,
            setNumber,
            workoutLog,
          }
        })

        setWorkouts(normalized)
        setError(null)
      } catch (err) {
        if (!ignore) {
          setError(err.message || 'Failed to load workout history.')
        }
      } finally {
        if (!ignore) {
          setLoading(false)
        }
      }
    }

    loadHistory()

    return () => {
      ignore = true
    }
  }, [refreshKey, localRefreshKey])

  const handleEditStart = (workout) => {
    setEditingId(workout.exerciseSetId)
    setEditWeight(workout.weight !== undefined && workout.weight !== null ? workout.weight : '')
    setEditReps(workout.reps !== undefined && workout.reps !== null ? workout.reps : '')
  }

  const handleEditCancel = () => {
    setEditingId(null)
    setEditWeight('')
    setEditReps('')
  }

  const handleSave = async (workout) => {
    if (actionLoading) return
    if (!workout.exerciseSetId) {
      alert('Cannot update: set ID is missing.')
      return
    }

    const weightNum = parseFloat(editWeight)
    const repsNum = parseInt(editReps, 10)

    if (isNaN(weightNum) || weightNum < 0) {
      alert('Please enter a valid weight (0 or greater).')
      return
    }

    if (isNaN(repsNum) || repsNum <= 0) {
      alert('Please enter a valid number of reps (greater than 0).')
      return
    }

    setActionLoading(true)
    try {
      const payload = {
        weight: weightNum,
        reps: repsNum,
        setNumber: workout.setNumber ?? 1,
      }
      if (workout.workoutLog) {
        payload.workoutLog = workout.workoutLog
      }

      await updateExerciseSet(workout.exerciseSetId, payload)
      handleEditCancel()
      setLocalRefreshKey((prev) => prev + 1)
    } catch (e) {
      alert('Failed to save changes: ' + (e.message || e))
    } finally {
      setActionLoading(false)
    }
  }

  const handleDelete = async (workout) => {
    if (actionLoading) return
    if (!workout.exerciseSetId) {
      alert('Cannot delete: set ID is missing.')
      return
    }

    if (!window.confirm('Delete this set?')) {
      return
    }

    setActionLoading(true)
    try {
      await deleteExerciseSet(workout.exerciseSetId)
      if (editingId === workout.exerciseSetId) {
        handleEditCancel()
      }
      setLocalRefreshKey((prev) => prev + 1)
    } catch (e) {
      alert('Failed to delete: ' + (e.message || e))
    } finally {
      setActionLoading(false)
    }
  }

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
            {workouts.map((workout, index) => (
              <li
                key={workout.exerciseSetId ? `set-${workout.exerciseSetId}` : `workout-${workout.id}-${index}`}
                className="workout-history-item"
              >
                <div className="workout-item-header">
                  <span className="workout-item-name">{workout.exerciseName}</span>
                  <span className="workout-item-date">{workout.workoutDate}</span>
                </div>

                {editingId !== null && editingId === workout.exerciseSetId ? (
                  <div className="workout-item-stats workout-edit-form">
                    <input
                      type="number"
                      className="workout-edit-input"
                      value={editWeight}
                      min="0"
                      step="0.5"
                      onChange={(e) => setEditWeight(e.target.value)}
                      disabled={actionLoading}
                      aria-label="Weight in kg"
                    />
                    <span className="workout-unit">kg</span>

                    <input
                      type="number"
                      className="workout-edit-input"
                      value={editReps}
                      min="1"
                      onChange={(e) => setEditReps(e.target.value)}
                      disabled={actionLoading}
                      aria-label="Reps"
                    />
                    <span className="workout-unit">reps</span>

                    <div className="workout-actions">
                      <button
                        type="button"
                        className="workout-btn"
                        onClick={() => handleSave(workout)}
                        disabled={actionLoading}
                      >
                        {actionLoading ? 'Saving...' : 'Save'}
                      </button>
                      <button
                        type="button"
                        className="workout-btn"
                        onClick={handleEditCancel}
                        disabled={actionLoading}
                      >
                        Cancel
                      </button>
                    </div>
                  </div>
                ) : (
                  <div className="workout-item-stats">
                    <span className="workout-stat-badge">
                      <strong>{workout.weight}</strong> kg
                    </span>
                    <span className="workout-stat-badge">
                      <strong>{workout.reps}</strong> reps
                    </span>

                    {workout.exerciseSetId ? (
                      <span className="workout-stat-badge">
                        <button
                          type="button"
                          onClick={() => handleEditStart(workout)}
                          disabled={actionLoading}
                        >
                          Edit
                        </button>
                        <button
                          type="button"
                          onClick={() => handleDelete(workout)}
                          disabled={actionLoading}
                          style={{ marginLeft: '4px' }}
                        >
                          Delete
                        </button>
                      </span>
                    ) : (
                      <span className="workout-no-id">(no set ID – cannot edit/delete)</span>
                    )}
                  </div>
                )}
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
          flex-wrap: wrap;
          align-items: center;
          gap: 10px;
        }

        .workout-stat-badge {
          font-size: 13px;
          color: var(--text-h);
          background-color: var(--accent-bg, rgba(59, 130, 246, 0.1));
          border: 1px solid var(--border);
          border-radius: 6px;
          padding: 4px 10px;
          display: inline-flex;
          align-items: center;
        }

        .workout-stat-badge button {
          margin-left: 6px;
          background: none;
          border: none;
          color: var(--accent);
          cursor: pointer;
          font-size: 13px;
        }

        .workout-stat-badge button:hover {
          text-decoration: underline;
        }

        .workout-stat-badge button:disabled {
          cursor: not-allowed;
          opacity: 0.5;
        }

        .workout-stat-badge strong {
          color: var(--accent);
          font-weight: 600;
        }

        .workout-edit-form {
          display: flex;
          flex-wrap: wrap;
          align-items: center;
          gap: 8px;
        }

        .workout-edit-input {
          width: 58px;
          padding: 3px 6px;
          font-size: 13px;
          border: 1px solid var(--border);
          border-radius: 4px;
          background: var(--bg);
          color: var(--text-h);
        }

        .workout-edit-input:focus {
          outline: none;
          border-color: var(--accent);
        }

        .workout-unit {
          font-size: 13px;
          color: var(--text);
        }

        .workout-actions {
          display: inline-flex;
          align-items: center;
          gap: 4px;
          margin-left: auto;
        }

        .workout-btn {
          background: none;
          border: 1px solid var(--border);
          border-radius: 4px;
          color: var(--accent);
          cursor: pointer;
          font-size: 12px;
          padding: 2px 8px;
          transition: background-color 0.15s ease, border-color 0.15s ease;
        }

        .workout-btn:hover:not(:disabled) {
          background-color: var(--accent-bg, rgba(59, 130, 246, 0.1));
          border-color: var(--accent);
        }

        .workout-btn:disabled {
          cursor: not-allowed;
          opacity: 0.5;
        }

        .workout-no-id {
          color: #888;
          font-size: 12px;
          margin-left: 8px;
        }
      `}</style>
    </section>
  )
}

export default WorkoutHistory
