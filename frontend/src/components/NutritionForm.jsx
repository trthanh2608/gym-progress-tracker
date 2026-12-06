import { useState } from 'react'
import { createNutritionLog } from '../services/api'
import './NutritionForm.css'

function NutritionForm({ onNutritionAdded }) {
  const [calories, setCalories] = useState('')
  const [protein, setProtein] = useState('')
  const [carbs, setCarbs] = useState('')
  const [fat, setFat] = useState('')
  const [logDate, setLogDate] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [successMessage, setSuccessMessage] = useState(null)
  const [error, setError] = useState(null)

  const handleSubmit = async (e) => {
    e.preventDefault()
    if (submitting) return
    setSubmitting(true)
    setError(null)
    setSuccessMessage(null)
    try {
      const payload = {
        calories: parseFloat(calories),
        protein: parseFloat(protein),
        carbs: parseFloat(carbs),
        fat: parseFloat(fat),
        logDate,
      }
      await createNutritionLog(payload)
      setSuccessMessage('Nutrition log saved successfully!')
      // reset fields
      setCalories('')
      setProtein('')
      setCarbs('')
      setFat('')
      setLogDate('')
      if (typeof onNutritionAdded === 'function') {
        onNutritionAdded()
      }
    } catch (err) {
      setError(err.message || 'Failed to save nutrition log.')
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section className="card nutrition-form-card">
      <h2 className="form-title">Log Nutrition</h2>
      {successMessage && <p className="success-message">{successMessage}</p>}
      {error && <p className="error-message">{error}</p>}
      <form onSubmit={handleSubmit} className="nutrition-form">
        <div className="form-group">
          <label htmlFor="calories" className="form-label">Calories (kcal)</label>
          <input id="calories" type="number" value={calories} onChange={(e) => setCalories(e.target.value)} placeholder="e.g. 2100" className="form-control" min="0" step="0.1" disabled={submitting} required />
        </div>
        <div className="form-group">
          <label htmlFor="protein" className="form-label">Protein (g)</label>
          <input id="protein" type="number" value={protein} onChange={(e) => setProtein(e.target.value)} placeholder="e.g. 120" className="form-control" min="0" step="0.1" disabled={submitting} required />
        </div>
        <div className="form-group">
          <label htmlFor="carbs" className="form-label">Carbs (g)</label>
          <input id="carbs" type="number" value={carbs} onChange={(e) => setCarbs(e.target.value)} placeholder="e.g. 250" className="form-control" min="0" step="0.1" disabled={submitting} required />
        </div>
        <div className="form-group">
          <label htmlFor="fat" className="form-label">Fat (g)</label>
          <input id="fat" type="number" value={fat} onChange={(e) => setFat(e.target.value)} placeholder="e.g. 70" className="form-control" min="0" step="0.1" disabled={submitting} required />
        </div>
        <div className="form-group">
          <label htmlFor="logDate" className="form-label">Date</label>
          <input id="logDate" type="date" value={logDate} onChange={(e) => setLogDate(e.target.value)} className="form-control" disabled={submitting} required />
        </div>
        <button type="submit" className="submit-button" disabled={submitting}>
          {submitting ? 'Saving...' : 'Save Nutrition'}
        </button>
      </form>
    </section>
  )
}

export default NutritionForm
