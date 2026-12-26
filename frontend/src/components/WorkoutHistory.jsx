import { useRef, useState } from 'react'
import WorkoutDeleteDialog from './WorkoutDeleteDialog'
import WorkoutSetDialog from './WorkoutSetDialog'
import { getExerciseImage } from '../utils/exerciseMedia'
import './WorkoutHistory.css'

const SUCCESS_MESSAGES = {
  add: 'Set added.',
  edit: 'Set updated.',
  delete: 'Set deleted.',
  'delete-workout': 'Workout deleted.',
}

function WorkoutHistory({ collection, onWorkoutDeleted }) {
  const { records: workouts, loading, error, refresh } = collection
  const headingRef = useRef(null)
  const [action, setAction] = useState(null)
  const [notice, setNotice] = useState('')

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
    refresh()
    if (completed.mode === 'delete-workout') {
      onWorkoutDeleted?.(completed.workout.exerciseId)
    }
    headingRef.current?.focus()
  }

  return (
    <section className="workout-history-section">
      <h2 ref={headingRef} tabIndex={-1}>Workout History</h2>

      {notice && <p className="success-message" role="status">{notice}</p>}
      {loading && <p className="status-message" role="status">Loading workout history...</p>}
      {error && (
        <div className="collection-error-row">
          <p className="error-message" role="alert">Error: {error}</p>
          {typeof refresh === 'function' && (
            <button type="button" className="retry-button" onClick={refresh} disabled={loading}>
              Retry
            </button>
          )}
        </div>
      )}

      {!loading && !error && (
        workouts.length === 0 ? (
          <p className="status-message">No workouts logged yet.</p>
        ) : (
          <ul className="workout-history-list">
            {workouts.map((workout, index) => {
              const workoutLabel = `${workout.exerciseName} on ${workout.workoutDate}`
              const canAddSet = Number.isInteger(Number(workout.id)) && Number(workout.id) > 0
              const thumbSrc = getExerciseImage(workout.exerciseName)
              return (
                <li
                  key={`workout-${workout.id}-${index}`}
                  className="workout-history-item"
                >
                  <div className="workout-item-header">
                    <div className="workout-item-lead">
                      {thumbSrc && (
                        <div className="workout-item-thumb-wrap">
                          <img
                            src={thumbSrc}
                            alt=""
                            className="workout-item-thumb"
                            loading="lazy"
                          />
                        </div>
                      )}
                      <div className="workout-item-heading">
                        <span className="workout-item-name">{workout.exerciseName}</span>
                        <span className="workout-item-date">{workout.workoutDate}</span>
                      </div>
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
    </section>
  )
}

export default WorkoutHistory
