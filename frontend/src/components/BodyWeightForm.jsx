import { useState } from 'react'
import { createBodyWeightLog } from '../services/api'
import './BodyWeightForm.css'

function BodyWeightForm({ onWeightAdded }) {
  const [weight, setWeight] = useState('')
  const [logDate, setLogDate] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [successMessage, setSuccessMessage] = useState(null)
  const [error, setError] = useState(null)

  const handleSubmit = async (e) => {
    e.preventDefault()

    if (submitting) {
      return
    }

    setSubmitting(true)
    setError(null)
    setSuccessMessage(null)

    try {
      const payload = {
        weight: parseFloat(weight),
        logDate,
      }

      await createBodyWeightLog(payload)
      setSuccessMessage('Body weight logged successfully!')
      setWeight('')
      setLogDate('')

      if (typeof onWeightAdded === 'function') {
        onWeightAdded()
      }
    } catch (err) {
      setError(err.message || 'Failed to save body weight.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="card body-weight-form-card">
      <h2 className="form-title">Log Body Weight</h2>

      {successMessage && <p className="success-message">{successMessage}</p>}
      {error && <p className="error-message">{error}</p>}

      <form onSubmit={handleSubmit} className="body-weight-form">
        <div className="form-group">
          <label htmlFor="body-weight" className="form-label">
            Weight (kg)
          </label>
          <input
            id="body-weight"
            type="number"
            value={weight}
            onChange={(e) => setWeight(e.target.value)}
            placeholder="e.g. 72.5"
            className="form-control"
            min="1"
            step="0.1"
            disabled={submitting}
            required
          />
        </div>

        <div className="form-group">
          <label htmlFor="measurement-date" className="form-label">
            Measurement Date
          </label>
          <input
            id="measurement-date"
            type="date"
            value={logDate}
            onChange={(e) => setLogDate(e.target.value)}
            className="form-control"
            disabled={submitting}
            required
          />
        </div>

        <button
          type="submit"
          className="submit-button"
          disabled={submitting}
        >
          {submitting ? 'Saving...' : 'Log Weight'}
        </button>
      </form>
    </section>
  )
}

export default BodyWeightForm
