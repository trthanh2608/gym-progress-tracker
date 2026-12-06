import { useState, useEffect, useRef } from 'react'
import { getExercises, createWorkoutLog } from '../services/api'
import { MAX_REPS, validateWorkoutCreateDraft } from '../utils/workoutValidation'
import './WorkoutForm.css'

function WorkoutForm({ onWorkoutAdded }) {
  // Exercises list and loading/error state
  const [exercises, setExercises] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)

  // Local state for each form field
  const [exercise, setExercise] = useState('')
  const [workoutDate, setWorkoutDate] = useState('')
  const [weight, setWeight] = useState('')
  const [reps, setReps] = useState('')
  const [fieldErrors, setFieldErrors] = useState({})

  // Submission state
  const [submitting, setSubmitting] = useState(false)
  const [successMessage, setSuccessMessage] = useState(null)
  const [submitError, setSubmitError] = useState(null)
  const inFlight = useRef(false)

  // Fetch exercises when component mounts
  useEffect(() => {
    const controller = new AbortController()
    async function loadExercises() {
      try {
        const data = await getExercises({ signal: controller.signal })
        if (!controller.signal.aborted) {
          setExercises(data)
        }
      } catch (err) {
        if (!controller.signal.aborted && err.name !== 'AbortError') {
          setError(err.message)
        }
      } finally {
        if (!controller.signal.aborted) {
          setLoading(false)
        }
      }
    }

    loadExercises()
    return () => controller.abort()
  }, [])

  function clearFieldError(name) {
    setFieldErrors((previous) => (previous[name] ? { ...previous, [name]: undefined } : previous))
    setSubmitError(null)
    setSuccessMessage(null)
  }

  // Handle form submission
  const handleSubmit = async (e) => {
    e.preventDefault()

    if (inFlight.current || submitting) {
      return
    }

    setSubmitError(null)
    setSuccessMessage(null)

    const validation = validateWorkoutCreateDraft({ exercise, workoutDate, weight, reps })
    setFieldErrors(validation.errors)
    if (!validation.payload) {
      const firstInvalid = Object.keys(validation.errors)[0]
      e.currentTarget.elements.namedItem(firstInvalid)?.focus()
      return
    }

    inFlight.current = true
    setSubmitting(true)
    try {
      await createWorkoutLog(validation.payload)
      setSuccessMessage('Workout logged successfully!')
      setExercise('')
      setWorkoutDate('')
      setWeight('')
      setReps('')
      setFieldErrors({})
      if (typeof onWorkoutAdded === 'function') {
        onWorkoutAdded(validation.payload.exerciseId)
      }
    } catch (err) {
      if (err.name !== 'AbortError') {
        setSubmitError(err instanceof TypeError
          ? 'Cannot reach the server. Check your connection and try again.'
          : err.message || 'Failed to submit workout.')
      }
    } finally {
      inFlight.current = false
      setSubmitting(false)
    }
  }

  return (
    <section className="card workout-form-card">
      <h2 className="form-title">Log Workout</h2>

      {loading && <p className="status-message">Loading exercises...</p>}
      {error && <p className="error-message" role="alert">Error: {error}</p>}
      {successMessage && <p className="success-message" role="status">{successMessage}</p>}
      {submitError && <p className="error-message" role="alert">{submitError}</p>}

      <form onSubmit={handleSubmit} className="workout-form" noValidate aria-busy={submitting}>
        <div className="form-group">
          <label htmlFor="exercise" className="form-label">
            Exercise
          </label>
          <select
            id="exercise"
            name="exercise"
            value={exercise}
            onChange={(e) => {
              setExercise(e.target.value)
              clearFieldError('exercise')
            }}
            className="form-control"
            disabled={loading || submitting}
            aria-invalid={Boolean(fieldErrors.exercise)}
            aria-describedby={fieldErrors.exercise ? 'exercise-error' : undefined}
            required
          >
            <option value="">Select an exercise</option>
            {exercises.map((item) => (
              <option key={item.id} value={item.id}>
                {item.name}
              </option>
            ))}
          </select>
          {fieldErrors.exercise && (
            <p id="exercise-error" className="field-error-message" role="alert">
              {fieldErrors.exercise}
            </p>
          )}
        </div>

        <div className="form-group">
          <label htmlFor="workoutDate" className="form-label">
            Workout Date
          </label>
          <input
            id="workoutDate"
            name="workoutDate"
            type="date"
            value={workoutDate}
            onChange={(e) => {
              setWorkoutDate(e.target.value)
              clearFieldError('workoutDate')
            }}
            className="form-control"
            disabled={loading || submitting}
            aria-invalid={Boolean(fieldErrors.workoutDate)}
            aria-describedby={fieldErrors.workoutDate ? 'workoutDate-error' : undefined}
            required
          />
          {fieldErrors.workoutDate && (
            <p id="workoutDate-error" className="field-error-message" role="alert">
              {fieldErrors.workoutDate}
            </p>
          )}
        </div>

        <div className="form-group">
          <label htmlFor="weight" className="form-label">
            Weight (kg)
          </label>
          <input
            id="weight"
            name="weight"
            type="number"
            value={weight}
            onChange={(e) => {
              setWeight(e.target.value)
              clearFieldError('weight')
            }}
            placeholder="e.g. 60"
            className="form-control"
            min="0"
            step="any"
            inputMode="decimal"
            disabled={loading || submitting}
            aria-invalid={Boolean(fieldErrors.weight)}
            aria-describedby={fieldErrors.weight ? 'weight-error' : undefined}
            required
          />
          {fieldErrors.weight && (
            <p id="weight-error" className="field-error-message" role="alert">
              {fieldErrors.weight}
            </p>
          )}
        </div>

        <div className="form-group">
          <label htmlFor="reps" className="form-label">
            Reps
          </label>
          <input
            id="reps"
            name="reps"
            type="number"
            value={reps}
            onChange={(e) => {
              setReps(e.target.value)
              clearFieldError('reps')
            }}
            placeholder="e.g. 10"
            className="form-control"
            min="1"
            max={MAX_REPS}
            step="1"
            inputMode="numeric"
            disabled={loading || submitting}
            aria-invalid={Boolean(fieldErrors.reps)}
            aria-describedby={fieldErrors.reps ? 'reps-error' : undefined}
            required
          />
          {fieldErrors.reps && (
            <p id="reps-error" className="field-error-message" role="alert">
              {fieldErrors.reps}
            </p>
          )}
        </div>

        <button
          type="submit"
          className="submit-button"
          disabled={loading || submitting}
        >
          {submitting ? 'Submitting...' : 'Submit Workout'}
        </button>
      </form>
    </section>
  )
}

export default WorkoutForm
