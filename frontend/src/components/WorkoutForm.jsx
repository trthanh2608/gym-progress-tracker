import { useState, useEffect } from 'react'
import { getExercises, createWorkoutLog } from '../services/api'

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

  // Submission state
  const [submitting, setSubmitting] = useState(false)
  const [successMessage, setSuccessMessage] = useState(null)
  const [submitError, setSubmitError] = useState(null)

  // Fetch exercises when component mounts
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

  // Handle form submission
  const handleSubmit = async (e) => {
    e.preventDefault()

    if (submitting) {
      return
    }

    setSubmitting(true)
    setSubmitError(null)
    setSuccessMessage(null)

    try {
      const payload = {
        exerciseId: Number(exercise),
        workoutDate,
        weight: parseFloat(weight),
        reps: parseInt(reps, 10),
      }

      await createWorkoutLog(payload)
      setSuccessMessage('Workout logged successfully!')
      setExercise('')
      setWorkoutDate('')
      setWeight('')
      setReps('')
      if (typeof onWorkoutAdded === 'function') {
        onWorkoutAdded(payload.exerciseId)
      }
    } catch (err) {
      setSubmitError(err.message || 'Failed to submit workout.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="card workout-form-card">
      <h2 className="form-title">Log Workout</h2>

      {loading && <p className="status-message">Loading exercises...</p>}
      {error && <p className="error-message">Error: {error}</p>}
      {successMessage && <p className="success-message">{successMessage}</p>}
      {submitError && <p className="error-message">{submitError}</p>}

      <form onSubmit={handleSubmit} className="workout-form">
        <div className="form-group">
          <label htmlFor="exercise" className="form-label">
            Exercise
          </label>
          <select
            id="exercise"
            value={exercise}
            onChange={(e) => setExercise(e.target.value)}
            className="form-control"
            disabled={loading || submitting}
            required
          >
            <option value="">Select an exercise</option>
            {exercises.map((item) => (
              <option key={item.id} value={item.id}>
                {item.name}
              </option>
            ))}
          </select>
        </div>

        <div className="form-group">
          <label htmlFor="workoutDate" className="form-label">
            Workout Date
          </label>
          <input
            id="workoutDate"
            type="date"
            value={workoutDate}
            onChange={(e) => setWorkoutDate(e.target.value)}
            className="form-control"
            disabled={loading || submitting}
            required
          />
        </div>

        <div className="form-group">
          <label htmlFor="weight" className="form-label">
            Weight (kg)
          </label>
          <input
            id="weight"
            type="number"
            value={weight}
            onChange={(e) => setWeight(e.target.value)}
            placeholder="e.g. 60"
            className="form-control"
            min="0"
            step="0.5"
            disabled={loading || submitting}
            required
          />
        </div>

        <div className="form-group">
          <label htmlFor="reps" className="form-label">
            Reps
          </label>
          <input
            id="reps"
            type="number"
            value={reps}
            onChange={(e) => setReps(e.target.value)}
            placeholder="e.g. 10"
            className="form-control"
            min="1"
            disabled={loading || submitting}
            required
          />
        </div>

        <button
          type="submit"
          className="submit-button"
          disabled={loading || submitting}
        >
          {submitting ? 'Submitting...' : 'Submit Workout'}
        </button>
      </form>

      <style>{`
        .workout-form-card {
          margin-top: 36px;
          text-align: left;
        }

        .form-title {
          font-size: 22px;
          font-weight: 600;
          margin: 0 0 20px;
          color: var(--text-h);
        }

        .success-message {
          font-size: 15px;
          color: #10b981;
          background: rgba(16, 185, 129, 0.1);
          border: 1px solid rgba(16, 185, 129, 0.3);
          border-radius: 8px;
          padding: 12px 16px;
          margin-bottom: 16px;
        }

        .workout-form {
          display: flex;
          flex-direction: column;
          gap: 16px;
          margin-top: 16px;
        }

        .form-group {
          display: flex;
          flex-direction: column;
          gap: 6px;
        }

        .form-label {
          font-size: 14px;
          font-weight: 500;
          color: var(--text-h);
        }

        .form-control {
          padding: 10px 12px;
          font-size: 15px;
          font-family: inherit;
          color: var(--text-h);
          background-color: var(--bg);
          border: 1px solid var(--border);
          border-radius: 8px;
          outline: none;
          box-sizing: border-box;
          transition: border-color 0.2s ease, box-shadow 0.2s ease;
        }

        .form-control:focus {
          border-color: var(--accent);
          box-shadow: 0 0 0 3px var(--accent-bg);
        }

        .form-control:disabled {
          opacity: 0.7;
          cursor: not-allowed;
        }

        .submit-button {
          margin-top: 8px;
          padding: 12px 20px;
          font-size: 15px;
          font-weight: 600;
          color: #fff;
          background-color: var(--accent);
          border: none;
          border-radius: 8px;
          cursor: pointer;
          transition: opacity 0.2s ease, transform 0.1s ease;
        }

        .submit-button:hover:not(:disabled) {
          opacity: 0.9;
        }

        .submit-button:active:not(:disabled) {
          transform: scale(0.98);
        }

        .submit-button:disabled {
          opacity: 0.6;
          cursor: not-allowed;
          transform: none;
        }
      `}</style>
    </section>
  )
}

export default WorkoutForm
