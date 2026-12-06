import { useEffect, useRef, useState } from 'react'
import { getWorkoutHistory } from '../services/api'
import { normalizeWorkoutHistory } from '../utils/workoutHistory'
import WorkoutDeleteDialog from './WorkoutDeleteDialog'
import WorkoutSetDialog from './WorkoutSetDialog'

const SUCCESS_MESSAGES = {
  add: 'Set added.',
  edit: 'Set updated.',
  delete: 'Set deleted.',
  'delete-workout': 'Workout deleted.',
}

function WorkoutHistory({ refreshKey, onSetChanged, onWorkoutDeleted }) {
  const headingRef = useRef(null)
  const [workouts, setWorkouts] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [localRefreshKey, setLocalRefreshKey] = useState(0)
  const [action, setAction] = useState(null)
  const [notice, setNotice] = useState('')

  useEffect(() => {
    const controller = new AbortController()

    async function loadHistory() {
      try {
        const data = await getWorkoutHistory({ signal: controller.signal })
        if (controller.signal.aborted) return
        setWorkouts(normalizeWorkoutHistory(data))
        setError(null)
      } catch (err) {
        if (!controller.signal.aborted && err.name !== 'AbortError') {
          setError(err instanceof TypeError
            ? 'Cannot reach the server. Check your connection and try again.'
            : err.message || 'Failed to load workout history.')
        }
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false)
        }
      }
    }

    loadHistory()
    return () => controller.abort()
  }, [refreshKey, localRefreshKey])

  function openDialog(mode, workout, set, opener) {
    setNotice('')
    setAction({ mode, workout, set, opener })
  }

  function dismissDialog() {
    if (action?.opener?.isConnected) {
      action.opener.focus()
    }
    setAction(null)
  }

  function finishMutation() {
    const completed = action
    setAction(null)
    setNotice(SUCCESS_MESSAGES[completed.mode] ?? 'Workout updated.')
    setLocalRefreshKey((prev) => prev + 1)
    if (completed.mode === 'delete-workout') {
      onWorkoutDeleted?.(completed.workout.exerciseId)
    } else {
      onSetChanged?.(completed.workout.exerciseId)
    }
    headingRef.current?.focus()
  }

  return (
    <section className="workout-history-section">
      <h2 ref={headingRef} tabIndex={-1}>Workout History</h2>

      {notice && <p className="success-message" role="status">{notice}</p>}
      {loading && <p className="status-message" role="status">Loading workout history...</p>}
      {error && <p className="error-message" role="alert">Error: {error}</p>}

      {!loading && !error && (
        workouts.length === 0 ? (
          <p className="status-message">No workouts logged yet.</p>
        ) : (
          <ul className="workout-history-list">
            {workouts.map((workout, index) => {
              const workoutLabel = `${workout.exerciseName} on ${workout.workoutDate}`
              const canAddSet = Number.isInteger(Number(workout.id)) && Number(workout.id) > 0
              return (
                <li
                  key={`workout-${workout.id}-${index}`}
                  className="workout-history-item"
                >
                  <div className="workout-item-header">
                    <div className="workout-item-heading">
                      <span className="workout-item-name">{workout.exerciseName}</span>
                      <span className="workout-item-date">{workout.workoutDate}</span>
                    </div>
                    {canAddSet && (
                      <div className="log-entry-actions">
                        <button
                          type="button"
                          className="log-action"
                          aria-label={`Add set to ${workoutLabel}`}
                          onClick={(event) => openDialog('add', workout, null, event.currentTarget)}
                        >
                          Add Set
                        </button>
                        {workout.sets.length === 0 && (
                          <button
                            type="button"
                            className="log-action log-action--danger"
                            aria-label={`Delete workout ${workoutLabel}`}
                            onClick={(event) => openDialog('delete-workout', workout, null, event.currentTarget)}
                          >
                            Delete Workout
                          </button>
                        )}
                      </div>
                    )}
                  </div>

                  {workout.sets.length === 0 ? (
                    <p className="workout-empty-sets">No sets recorded yet.</p>
                  ) : (
                    <ul className="workout-set-list">
                      {workout.sets.map((set, setIdx) => {
                        const setLabel = `Set ${set.setNumber} of ${workoutLabel}`
                        return (
                          <li
                            key={set.id != null ? `set-${set.id}` : `workout-${workout.id}-set-${setIdx}`}
                            className="workout-set-row"
                          >
                            <div className="workout-set-metrics">
                              <span className="workout-set-number">Set {set.setNumber}</span>
                              <span className="workout-stat-badge">
                                <strong>{set.weight}</strong> kg
                              </span>
                              <span className="workout-stat-badge">
                                <strong>{set.reps}</strong> reps
                              </span>
                            </div>

                            {set.id != null ? (
                              <div className="log-entry-actions">
                                <button
                                  type="button"
                                  className="log-action"
                                  aria-label={`Edit ${setLabel}`}
                                  onClick={(event) => openDialog('edit', workout, set, event.currentTarget)}
                                >
                                  Edit
                                </button>
                                <button
                                  type="button"
                                  className="log-action log-action--danger"
                                  aria-label={`Delete ${setLabel}`}
                                  onClick={(event) => openDialog('delete', workout, set, event.currentTarget)}
                                >
                                  Delete
                                </button>
                              </div>
                            ) : (
                              <span className="workout-no-id">(set ID unavailable)</span>
                            )}
                          </li>
                        )
                      })}
                    </ul>
                  )}
                </li>
              )
            })}
          </ul>
        )
      )}

      {action && (
        action.mode === 'delete-workout' ? (
          <WorkoutDeleteDialog
            workout={action.workout}
            onDismiss={dismissDialog}
            onSuccess={finishMutation}
          />
        ) : (
          <WorkoutSetDialog
            workout={action.workout}
            set={action.set}
            mode={action.mode}
            isLastSet={action.mode === 'delete' && action.workout.sets.length === 1}
            onDismiss={dismissDialog}
            onSuccess={finishMutation}
          />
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
          grid-template-columns: repeat(auto-fill, minmax(min(100%, 280px), 1fr));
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
          overflow-wrap: anywhere;
          transition: border-color 0.2s ease, transform 0.2s ease;
        }

        .workout-history-item:hover {
          border-color: var(--accent);
          transform: translateY(-2px);
        }

        .workout-item-header {
          display: flex;
          flex-wrap: wrap;
          justify-content: space-between;
          align-items: flex-start;
          gap: 8px;
        }

        .workout-item-heading {
          display: flex;
          flex-direction: column;
          gap: 2px;
          min-width: 0;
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

        .workout-empty-sets {
          margin: 0;
          font-size: 14px;
          color: var(--text);
          font-style: italic;
        }

        .workout-set-list {
          list-style: none;
          padding: 0;
          margin: 0;
          display: flex;
          flex-direction: column;
          gap: 8px;
        }

        .workout-set-row {
          display: flex;
          flex-wrap: wrap;
          align-items: center;
          justify-content: space-between;
          gap: 8px;
          padding-top: 8px;
          border-top: 1px solid var(--border);
        }

        .workout-set-metrics {
          display: flex;
          flex-wrap: wrap;
          align-items: center;
          gap: 8px;
        }

        .workout-set-number {
          font-size: 13px;
          font-weight: 600;
          color: var(--text);
          min-width: 42px;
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
          gap: 4px;
        }

        .workout-stat-badge strong {
          color: var(--accent);
          font-weight: 600;
        }

        .workout-no-id {
          color: #888;
          font-size: 12px;
        }

        .log-dialog-note {
          margin: 0;
          font-size: 0.875rem;
          color: var(--text);
        }
      `}</style>
    </section>
  )
}

export default WorkoutHistory
